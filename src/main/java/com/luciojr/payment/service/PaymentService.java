package com.luciojr.payment.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.luciojr.payment.config.KafkaConfig;
import com.luciojr.payment.domain.DlqRecord;
import com.luciojr.payment.domain.IdempotencyRecord;
import com.luciojr.payment.domain.OutboxEvent;
import com.luciojr.payment.domain.Payment;
import com.luciojr.payment.domain.PaymentMethod;
import com.luciojr.payment.domain.PaymentStatus;
import com.luciojr.payment.dto.DlqRecordDTO;
import com.luciojr.payment.dto.PaymentRequestDTO;
import com.luciojr.payment.dto.PaymentResponseDTO;
import com.luciojr.payment.dto.ReconciliationSummaryDTO;
import com.luciojr.payment.dto.ReplayDlqRequestDTO;
import com.luciojr.payment.event.PaymentEvent;
import com.luciojr.payment.observability.PaymentMetrics;
import com.luciojr.payment.repository.DlqRecordRepository;
import com.luciojr.payment.repository.IdempotencyRepository;
import com.luciojr.payment.repository.OutboxEventRepository;
import com.luciojr.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9._:-]{8,128}");
    private static final DateTimeFormatter EXPIRY_FORMAT = DateTimeFormatter.ofPattern("MM/yy");

    private final PaymentRepository paymentRepository;
    private final IdempotencyRepository idempotencyRepository;
    private final OutboxEventRepository outboxRepository;
    private final DlqRecordRepository dlqRepository;
    private final ObjectMapper objectMapper;
    private final PaymentMetrics metrics;

    public PaymentService(PaymentRepository paymentRepository,
                          IdempotencyRepository idempotencyRepository,
                          OutboxEventRepository outboxRepository,
                          DlqRecordRepository dlqRepository,
                          ObjectMapper objectMapper,
                          PaymentMetrics metrics) {
        this.paymentRepository = paymentRepository;
        this.idempotencyRepository = idempotencyRepository;
        this.outboxRepository = outboxRepository;
        this.dlqRepository = dlqRepository;
        this.objectMapper = objectMapper;
        this.metrics = metrics;
    }

    @Transactional
    public PaymentResponseDTO processPayment(String idempotencyKey, PaymentRequestDTO request) {
        validateIdempotencyKey(idempotencyKey);
        validateRequest(request);
        String fingerprint = fingerprint(request);

        Optional<IdempotencyRecord> existingKey = idempotencyRepository.findByIdempotencyKey(idempotencyKey);
        if (existingKey.isPresent()) {
            IdempotencyRecord record = existingKey.get();
            if (record.getRequestFingerprint() != null
                    && !record.getRequestFingerprint().equals(fingerprint)) {
                throw new IdempotencyConflictException(
                        "A Idempotency-Key já foi usada com dados diferentes. Use uma nova chave para outro pagamento.");
            }
            Payment existingPayment = paymentRepository.findById(record.getPaymentId())
                    .orElseThrow(() -> new IllegalStateException("Registro de pagamento associado não encontrado"));
            metrics.idempotentReplay();
            log.info("[Idempotency] Requisição repetida; retornando paymentId={}", existingPayment.getId());
            return PaymentResponseDTO.fromEntity(existingPayment,
                    "Transação idempotente: requisição já registrada. Nenhum novo pagamento foi criado.");
        }

        String paymentId = "pay_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String maskedCard = request.card() == null ? null : request.card().toMaskedNumber();
        Payment payment = new Payment(
                paymentId, idempotencyKey, request.customerId(), request.amount(),
                request.getEffectiveCurrency(), request.paymentMethod(), maskedCard);
        paymentRepository.save(payment);
        idempotencyRepository.save(new IdempotencyRecord(idempotencyKey, paymentId, 202, fingerprint));

        PaymentEvent event = PaymentEvent.create(
                paymentId, idempotencyKey, payment.getCustomerId(), payment.getAmount(),
                payment.getCurrency(), payment.getPaymentMethod(), maskedCard);
        saveOutbox(event, Instant.now());
        metrics.paymentCreated();

        return PaymentResponseDTO.fromEntity(payment,
                "Pagamento aceito e registrado para processamento assíncrono via outbox/Kafka.");
    }

    public Optional<PaymentResponseDTO> getPaymentById(String paymentId) {
        return paymentRepository.findById(paymentId)
                .map(p -> PaymentResponseDTO.fromEntity(p, "Status da transação recuperado."));
    }

    public Page<PaymentResponseDTO> listPayments(PaymentStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        Page<Payment> payments = status == null
                ? paymentRepository.findAllByOrderByCreatedAtDesc(pageable)
                : paymentRepository.findByStatusOrderByCreatedAtDesc(status, pageable);
        return payments.map(p -> PaymentResponseDTO.fromEntity(p, "Status da transação recuperado."));
    }

    public Page<DlqRecordDTO> listDlq(int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        return dlqRepository.findAllByOrderByCreatedAtDesc(pageable).map(DlqRecordDTO::fromEntity);
    }

    @Transactional
    public PaymentResponseDTO replayDlq(Long dlqRecordId, ReplayDlqRequestDTO request) {
        DlqRecord record = dlqRepository.findById(dlqRecordId)
                .orElseThrow(() -> new ResourceNotFoundException("Registro de DLQ não encontrado: " + dlqRecordId));
        Payment payment = paymentRepository.findById(record.getPaymentId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Pagamento associado à DLQ não encontrado: " + record.getPaymentId()));
        if (payment.getStatus() != PaymentStatus.FAILED_SENT_TO_DLQ) {
            throw new IllegalStateException(
                    "Somente pagamentos em FAILED_SENT_TO_DLQ podem ser reprocessados; status atual: "
                            + payment.getStatus());
        }

        payment.prepareForReplay();
        paymentRepository.save(payment);
        PaymentEvent event = PaymentEvent.create(
                payment.getId(), payment.getIdempotencyKey(), payment.getCustomerId(), payment.getAmount(),
                payment.getCurrency(), payment.getPaymentMethod(), payment.getMaskedCard());
        saveOutbox(event, Instant.now());
        record.markReplayRequested(request.actor().trim(), request.reason().trim());
        dlqRepository.save(record);
        metrics.dlqReplay();
        log.info("[DLQ] Reprocessamento solicitado paymentId={} dlqRecordId={} actor={}",
                payment.getId(), record.getId(), request.actor());
        return PaymentResponseDTO.fromEntity(payment,
                "Reprocessamento registrado na outbox com auditoria do operador.");
    }

    public ReconciliationSummaryDTO reconciliationSummary() {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (PaymentStatus status : PaymentStatus.values()) {
            byStatus.put(status.name(), paymentRepository.countByStatus(status));
        }
        return new ReconciliationSummaryDTO(
                Instant.now(),
                byStatus,
                paymentRepository.sumAmountByStatus(PaymentStatus.APPROVED),
                dlqRepository.countByStatus("OPEN"),
                outboxRepository.countByStatus(OutboxEvent.Status.PENDING),
                outboxRepository.countByStatus(OutboxEvent.Status.FAILED),
                paymentRepository.countByStatusAndCreatedAtBefore(
                        PaymentStatus.PROCESSING, Instant.now().minus(Duration.ofMinutes(15))),
                "Resumo operacional do banco local; não é conciliação com adquirente ou extrato bancário.");
    }

    private void saveOutbox(PaymentEvent event, Instant availableAt) {
        try {
            outboxRepository.save(new OutboxEvent(
                    event.eventId(), event.paymentId(), KafkaConfig.PAYMENTS_TOPIC,
                    objectMapper.writeValueAsString(event), availableAt));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Falha ao serializar evento para a outbox", ex);
        }
    }

    private void validateIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || !IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw new IllegalArgumentException(
                    "Idempotency-Key deve ter de 8 a 128 caracteres e usar letras, números, ponto, hífen, sublinhado ou dois-pontos.");
        }
    }

    private void validateRequest(PaymentRequestDTO request) {
        if (request == null) {
            throw new IllegalArgumentException("Dados do pagamento são obrigatórios.");
        }
        if (request.paymentMethod() == PaymentMethod.CREDIT_CARD && request.card() == null) {
            throw new IllegalArgumentException("Dados do cartão são obrigatórios para CREDIT_CARD.");
        }
        if (request.card() != null) {
            String digits = request.card().digitsOnly();
            if (digits.length() < 13 || digits.length() > 19 || !passesLuhn(digits)) {
                throw new IllegalArgumentException("Número de cartão inválido para a simulação.");
            }
            YearMonth expiry = YearMonth.parse(request.card().expirationDate(), EXPIRY_FORMAT);
            if (expiry.isBefore(YearMonth.now())) {
                throw new IllegalArgumentException("Cartão expirado.");
            }
        }
    }

    private boolean passesLuhn(String digits) {
        int sum = 0;
        boolean doubleDigit = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (doubleDigit) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            doubleDigit = !doubleDigit;
        }
        return sum % 10 == 0;
    }

    private String fingerprint(PaymentRequestDTO request) {
        String masked = request.card() == null ? "" : request.card().toMaskedNumber()
                + "|" + request.card().holderName().trim().toUpperCase()
                + "|" + request.card().expirationDate();
        String canonical = String.join("|",
                request.customerId(),
                request.amount().setScale(2).toPlainString(),
                request.getEffectiveCurrency(),
                request.paymentMethod().name(),
                masked);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 indisponível", ex);
        }
    }
}
