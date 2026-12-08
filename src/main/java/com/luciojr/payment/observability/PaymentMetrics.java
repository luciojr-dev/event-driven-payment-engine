package com.luciojr.payment.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class PaymentMetrics {

    private final Counter created;
    private final Counter idempotentReplays;
    private final Counter approved;
    private final Counter rejected;
    private final Counter sentToDlq;
    private final Counter dlqReplays;

    public PaymentMetrics(MeterRegistry registry) {
        this.created = Counter.builder("payment.created").description("Pagamentos aceitos").register(registry);
        this.idempotentReplays = Counter.builder("payment.idempotent_replays")
                .description("Requisições idempotentes repetidas").register(registry);
        this.approved = Counter.builder("payment.approved").description("Pagamentos aprovados").register(registry);
        this.rejected = Counter.builder("payment.rejected").description("Pagamentos rejeitados").register(registry);
        this.sentToDlq = Counter.builder("payment.dlq.sent").description("Pagamentos enviados à DLQ").register(registry);
        this.dlqReplays = Counter.builder("payment.dlq.replays").description("Reprocessamentos solicitados").register(registry);
    }

    public void paymentCreated() { created.increment(); }
    public void idempotentReplay() { idempotentReplays.increment(); }
    public void approved() { approved.increment(); }
    public void rejected() { rejected.increment(); }
    public void sentToDlq() { sentToDlq.increment(); }
    public void dlqReplay() { dlqReplays.increment(); }
}
