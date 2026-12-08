package com.luciojr.payment.service;

import com.luciojr.payment.domain.Payment;
import com.luciojr.payment.domain.PaymentStatus;
import com.luciojr.payment.event.PaymentEvent;
import com.luciojr.payment.observability.PaymentMetrics;
import com.luciojr.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class PaymentProcessorService {

    private static final Logger log = LoggerFactory.getLogger(PaymentProcessorService.class);

    private final PaymentRepository paymentRepository;
    private final AntifraudService antifraudService;
    private final SimulatedGatewayService gatewayService;
    private final PaymentMetrics metrics;

    public PaymentProcessorService(PaymentRepository paymentRepository,
                                   AntifraudService antifraudService,
                                   SimulatedGatewayService gatewayService,
                                   PaymentMetrics metrics) {
        this.paymentRepository = paymentRepository;
        this.antifraudService = antifraudService;
        this.gatewayService = gatewayService;
        this.metrics = metrics;
    }

    /**
     * Sem uma transação envolvente de propósito: quando o gateway sintético
     * lança timeout, o incremento de retry precisa permanecer persistido.
     * Cada save do repositório usa sua própria transação.
     */
    public void processEvent(PaymentEvent event) {
        Payment payment = paymentRepository.findById(event.paymentId())
                .orElseThrow(() -> new IllegalStateException("Pagamento não encontrado: " + event.paymentId()));

        if (payment.isTerminal() || payment.getStatus() == PaymentStatus.FAILED_SENT_TO_DLQ) {
            log.info("[Processor] Evento duplicado/tardio ignorado paymentId={} status={}",
                    payment.getId(), payment.getStatus());
            return;
        }

        AntifraudService.Decision decision = antifraudService.evaluate(payment);
        if (decision.rejected()) {
            payment.transitionTo(PaymentStatus.REJECTED_ANTIFRAUD);
            payment.setDecisionCode(decision.code());
            payment.setStatusReason(decision.explanation());
            paymentRepository.save(payment);
            metrics.rejected();
            log.warn("[Processor] Antifraude rejeitou paymentId={} code={}", payment.getId(), decision.code());
            return;
        }

        try {
            SimulatedGatewayService.Outcome outcome = gatewayService.authorize(payment);
            if (outcome == SimulatedGatewayService.Outcome.INSUFFICIENT_FUNDS) {
                payment.transitionTo(PaymentStatus.REJECTED_INSUFFICIENT_FUNDS);
                payment.setDecisionCode("INSUFFICIENT_FUNDS");
                payment.setStatusReason("Gateway sintético recusou por saldo/limite insuficiente.");
                paymentRepository.save(payment);
                metrics.rejected();
                return;
            }
        } catch (GatewayTimeoutException ex) {
            payment.setRetryCount(payment.getRetryCount() + 1);
            payment.setDecisionCode("GATEWAY_TIMEOUT");
            payment.setStatusReason("Timeout sintético do gateway; retry agendado pela outbox.");
            paymentRepository.save(payment);
            throw ex;
        }

        payment.transitionTo(PaymentStatus.APPROVED);
        payment.setDecisionCode("APPROVED_SYNTHETIC_GATEWAY");
        payment.setStatusReason("Aprovado pelo gateway sintético de demonstração.");
        paymentRepository.save(payment);
        metrics.approved();
        log.info("[Processor] Pagamento aprovado paymentId={}", payment.getId());
    }

    public void markAsDlq(String paymentId, String reason) {
        paymentRepository.findById(paymentId).ifPresent(payment -> {
            if (payment.getStatus() == PaymentStatus.PROCESSING) {
                payment.transitionTo(PaymentStatus.FAILED_SENT_TO_DLQ);
                payment.setDecisionCode("RETRIES_EXHAUSTED");
                payment.setStatusReason("Tentativas esgotadas; evento registrado na DLQ: " + reason);
                paymentRepository.save(payment);
                metrics.sentToDlq();
            }
        });
    }
}
