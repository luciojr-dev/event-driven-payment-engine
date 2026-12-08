package com.luciojr.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.luciojr.payment.config.PaymentProperties;
import com.luciojr.payment.domain.DlqRecord;
import com.luciojr.payment.domain.IdempotencyRecord;
import com.luciojr.payment.domain.OutboxEvent;
import com.luciojr.payment.domain.Payment;
import com.luciojr.payment.domain.PaymentMethod;
import com.luciojr.payment.domain.PaymentStatus;
import com.luciojr.payment.dto.CardDTO;
import com.luciojr.payment.dto.PaymentRequestDTO;
import com.luciojr.payment.dto.PaymentResponseDTO;
import com.luciojr.payment.dto.ReplayDlqRequestDTO;
import com.luciojr.payment.event.PaymentEvent;
import com.luciojr.payment.observability.PaymentMetrics;
import com.luciojr.payment.repository.DlqRecordRepository;
import com.luciojr.payment.repository.IdempotencyRepository;
import com.luciojr.payment.repository.OutboxEventRepository;
import com.luciojr.payment.repository.PaymentRepository;
import com.luciojr.payment.service.AntifraudService;
import com.luciojr.payment.service.GatewayTimeoutException;
import com.luciojr.payment.service.IdempotencyConflictException;
import com.luciojr.payment.service.PaymentProcessorService;
import com.luciojr.payment.service.PaymentService;
import com.luciojr.payment.service.SimulatedGatewayService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock private PaymentRepository paymentRepository;
    @Mock private IdempotencyRepository idempotencyRepository;
    @Mock private OutboxEventRepository outboxRepository;
    @Mock private DlqRecordRepository dlqRepository;
    @Mock private PaymentMetrics metrics;

    private PaymentService paymentService;
    private PaymentProcessorService processorService;

    @BeforeEach
    void setUp() {
        PaymentProperties properties = new PaymentProperties(
                new PaymentProperties.Security("", "", true),
                new PaymentProperties.Simulation(true),
                new PaymentProperties.Antifraud(new BigDecimal("5000.00"), 5, Duration.ofMinutes(10)),
                new PaymentProperties.Outbox(true, 50, 10, Duration.ofSeconds(1)),
                new PaymentProperties.Cors(List.of("http://localhost:3000")));
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        paymentService = new PaymentService(paymentRepository, idempotencyRepository,
                outboxRepository, dlqRepository, objectMapper, metrics);
        processorService = new PaymentProcessorService(paymentRepository,
                new AntifraudService(paymentRepository, properties),
                new SimulatedGatewayService(properties), metrics);
    }

    private PaymentRequestDTO request(String amount) {
        CardDTO card = new CardDTO("CLIENTE DEMONSTRACAO", "4111111111111111", "12/30", "123");
        return new PaymentRequestDTO("cust_1", new BigDecimal(amount), "BRL",
                PaymentMethod.CREDIT_CARD, card);
    }

    @Test
    @DisplayName("Pagamento novo é persistido com idempotência e outbox")
    void shouldPersistNewPaymentWithOutbox() {
        String key = "uuid-key-123";
        when(idempotencyRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentResponseDTO response = paymentService.processPayment(key, request("150.00"));

        assertNotNull(response);
        assertEquals(PaymentStatus.PROCESSING, response.status());
        assertEquals("**** **** **** 1111", response.maskedCard());
        verify(idempotencyRepository, times(1)).save(any(IdempotencyRecord.class));
        verify(outboxRepository, times(1)).save(any(OutboxEvent.class));
    }

    @Test
    @DisplayName("Chave repetida com mesmos dados retorna pagamento original sem nova outbox")
    void shouldReturnExistingPaymentWhenIdempotencyKeyRepeats() {
        String key = "uuid-key-duplicate";
        IdempotencyRecord record = new IdempotencyRecord(key, "pay_existing_123", 202);
        Payment existing = new Payment("pay_existing_123", key, "cust_1",
                new BigDecimal("150.00"), "BRL", PaymentMethod.CREDIT_CARD, "**** **** **** 1111");
        existing.transitionTo(PaymentStatus.APPROVED);
        when(idempotencyRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(record));
        when(paymentRepository.findById("pay_existing_123")).thenReturn(Optional.of(existing));

        PaymentResponseDTO response = paymentService.processPayment(key, request("150.00"));

        assertEquals("pay_existing_123", response.paymentId());
        assertTrue(response.message().contains("idempotente"));
        verify(outboxRepository, never()).save(any());
    }

    @Test
    @DisplayName("Chave repetida com dados diferentes gera conflito")
    void shouldRejectIdempotencyKeyReuseWithDifferentPayload() {
        String key = "uuid-key-conflict";
        IdempotencyRecord record = new IdempotencyRecord(key, "pay_existing_123", 202, "fingerprint-diferente");
        when(idempotencyRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(record));

        assertThrows(IdempotencyConflictException.class,
                () -> paymentService.processPayment(key, request("151.00")));
        verify(outboxRepository, never()).save(any());
    }

    @Test
    @DisplayName("Cartão sintético inválido pelo Luhn é rejeitado antes de persistir")
    void shouldRejectInvalidCard() {
        CardDTO card = new CardDTO("CLIENTE DEMONSTRACAO", "4111111111111112", "12/30", "123");
        PaymentRequestDTO invalid = new PaymentRequestDTO("cust_1", new BigDecimal("10.00"),
                "BRL", PaymentMethod.CREDIT_CARD, card);

        assertThrows(IllegalArgumentException.class,
                () -> paymentService.processPayment("uuid-key-invalid-card", invalid));
        verify(paymentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Antifraude explica rejeição acima do limite")
    void shouldRejectWhenAmountExceedsAntifraudThreshold() {
        Payment payment = new Payment("pay_fraud_1", "key-fraud-123", "cust_high",
                new BigDecimal("6000.00"), "BRL", PaymentMethod.CREDIT_CARD, "**** 9999");
        when(paymentRepository.findById("pay_fraud_1")).thenReturn(Optional.of(payment));

        processorService.processEvent(PaymentEvent.create(
                "pay_fraud_1", "key-fraud-123", "cust_high", new BigDecimal("6000.00"),
                "BRL", PaymentMethod.CREDIT_CARD, "**** 9999"));

        assertEquals(PaymentStatus.REJECTED_ANTIFRAUD, payment.getStatus());
        assertEquals("AMOUNT_ABOVE_LIMIT", payment.getDecisionCode());
        verify(paymentRepository, atLeastOnce()).save(payment);
    }

    @Test
    @DisplayName("Timeout sintético incrementa retry e sinaliza o consumidor")
    void shouldThrowTimeoutExceptionOnSpecificSimulatedAmount() {
        Payment payment = new Payment("pay_timeout_1", "key-timeout-123", "cust_timeout",
                new BigDecimal("999.99"), "BRL", PaymentMethod.CREDIT_CARD, "**** 1111");
        when(paymentRepository.findById("pay_timeout_1")).thenReturn(Optional.of(payment));

        assertThrows(GatewayTimeoutException.class, () -> processorService.processEvent(
                PaymentEvent.create("pay_timeout_1", "key-timeout-123", "cust_timeout",
                        new BigDecimal("999.99"), "BRL", PaymentMethod.CREDIT_CARD, "**** 1111")));
        assertEquals(1, payment.getRetryCount());
    }

    @Test
    @DisplayName("Evento duplicado em estado terminal é ignorado")
    void shouldIgnoreDuplicateTerminalEvent() {
        Payment payment = new Payment("pay_done_1", "key-done-123", "cust_done",
                new BigDecimal("100.00"), "BRL", PaymentMethod.CREDIT_CARD, "**** 1111");
        payment.transitionTo(PaymentStatus.APPROVED);
        when(paymentRepository.findById("pay_done_1")).thenReturn(Optional.of(payment));

        processorService.processEvent(PaymentEvent.create(
                "pay_done_1", "key-done-123", "cust_done", new BigDecimal("100.00"),
                "BRL", PaymentMethod.CREDIT_CARD, "**** 1111"));

        assertEquals(PaymentStatus.APPROVED, payment.getStatus());
        verify(paymentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Replay da DLQ volta para PROCESSING, audita operador e cria outbox")
    void shouldReplayDlqWithAudit() {
        Payment payment = new Payment("pay_dlq_1", "key-dlq-123", "cust_dlq",
                new BigDecimal("999.99"), "BRL", PaymentMethod.CREDIT_CARD, "**** 1111");
        payment.transitionTo(PaymentStatus.FAILED_SENT_TO_DLQ);
        DlqRecord record = new DlqRecord("pay_dlq_1", "timeout", "{}", 3);
        when(dlqRepository.findById(10L)).thenReturn(Optional.of(record));
        when(paymentRepository.findById("pay_dlq_1")).thenReturn(Optional.of(payment));

        PaymentResponseDTO response = paymentService.replayDlq(10L,
                new ReplayDlqRequestDTO("operador.demo", "Gateway sintético recuperado"));

        assertEquals(PaymentStatus.PROCESSING, response.status());
        assertEquals(1, response.processingCycle());
        assertEquals("REPLAY_REQUESTED", record.getStatus());
        assertEquals("operador.demo", record.getLastReplayBy());
        verify(outboxRepository, times(1)).save(any(OutboxEvent.class));
    }
}
