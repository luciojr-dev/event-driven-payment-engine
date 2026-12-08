package com.luciojr.payment.consumer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.luciojr.payment.config.KafkaConfig;
import com.luciojr.payment.domain.DlqRecord;
import com.luciojr.payment.domain.OutboxEvent;
import com.luciojr.payment.event.PaymentDlqEvent;
import com.luciojr.payment.event.PaymentEvent;
import com.luciojr.payment.producer.PaymentKafkaProducer;
import com.luciojr.payment.repository.DlqRecordRepository;
import com.luciojr.payment.repository.OutboxEventRepository;
import com.luciojr.payment.service.GatewayTimeoutException;
import com.luciojr.payment.service.PaymentProcessorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
public class PaymentKafkaConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentKafkaConsumer.class);
    private static final int MAX_ATTEMPTS = 3;

    private final PaymentProcessorService processorService;
    private final PaymentKafkaProducer producer;
    private final DlqRecordRepository dlqRecordRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public PaymentKafkaConsumer(PaymentProcessorService processorService,
                                PaymentKafkaProducer producer,
                                DlqRecordRepository dlqRecordRepository,
                                OutboxEventRepository outboxRepository,
                                ObjectMapper objectMapper) {
        this.processorService = processorService;
        this.producer = producer;
        this.dlqRecordRepository = dlqRecordRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = KafkaConfig.PAYMENTS_TOPIC, groupId = "payment-engine-group")
    public void consumePaymentEvent(String eventJson) {
        PaymentEvent event;
        try {
            event = objectMapper.readValue(eventJson, PaymentEvent.class);
            if (event.paymentId() == null || event.paymentId().isBlank()) {
                throw new IllegalArgumentException("paymentId ausente");
            }
        } catch (Exception ex) {
            // Não registrar o payload bruto: ele pode conter dados inesperados.
            String safePayload = "{\"malformed\":true,\"bytes\":" + (eventJson == null ? 0 : eventJson.length()) + "}";
            dlqRecordRepository.save(new DlqRecord(
                    "UNKNOWN", "Mensagem malformada: " + ex.getClass().getSimpleName(), safePayload, 0));
            log.error("[KafkaConsumer] Mensagem malformada registrada na DLQ sem logar o payload.");
            return;
        }

        try {
            processorService.processEvent(event);
        } catch (GatewayTimeoutException ex) {
            int attempt = event.retryCount() + 1;
            if (attempt >= MAX_ATTEMPTS) {
                handleExhaustedRetries(event, ex.getMessage(), attempt);
            } else {
                scheduleRetry(event, attempt);
            }
        } catch (Exception ex) {
            log.error("[KafkaConsumer] Erro não recuperável paymentId={} tipo={}",
                    event.paymentId(), ex.getClass().getSimpleName());
            handleExhaustedRetries(event, ex.getMessage(), event.retryCount() + 1);
        }
    }

    @KafkaListener(topics = KafkaConfig.PAYMENTS_DLQ_TOPIC, groupId = "payment-dlq-monitor-group")
    public void consumeDlqEvent(String dlqJson) {
        // Evita despejar payloads em log; a fonte auditável é dlq_records.
        log.warn("[DLQ-MONITOR] Novo evento recebido no tópico de DLQ ({} bytes).",
                dlqJson == null ? 0 : dlqJson.length());
    }

    private void scheduleRetry(PaymentEvent event, int attempt) {
        PaymentEvent retryEvent = event.withRetryCount(attempt);
        Duration backoff = Duration.ofMillis(500L * (1L << attempt));
        try {
            outboxRepository.save(new OutboxEvent(
                    retryEvent.eventId(), retryEvent.paymentId(), KafkaConfig.PAYMENTS_TOPIC,
                    objectMapper.writeValueAsString(retryEvent), Instant.now().plus(backoff)));
            log.warn("[KafkaConsumer] Retry durável agendado paymentId={} tentativa={}/{} backoffMs={}",
                    event.paymentId(), attempt, MAX_ATTEMPTS, backoff.toMillis());
        } catch (JsonProcessingException ex) {
            handleExhaustedRetries(event, "Falha ao agendar retry: " + ex.getMessage(), attempt);
        }
    }

    private void handleExhaustedRetries(PaymentEvent event, String reason, int attempts) {
        String safeReason = reason == null ? "Falha desconhecida" : reason.substring(0, Math.min(reason.length(), 512));
        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException ex) {
            payloadJson = "{\"paymentId\":\"" + event.paymentId() + "\"}";
        }

        processorService.markAsDlq(event.paymentId(), safeReason);
        dlqRecordRepository.save(new DlqRecord(event.paymentId(), safeReason, payloadJson, attempts));
        producer.publishToDlq(new PaymentDlqEvent(
                event.paymentId(), event.idempotencyKey(), safeReason, attempts, event, Instant.now()));
        log.error("[DLQ] Pagamento registrado para investigação paymentId={} tentativas={}",
                event.paymentId(), attempts);
    }
}
