package com.luciojr.payment.service;

import com.luciojr.payment.config.PaymentProperties;
import com.luciojr.payment.domain.OutboxEvent;
import com.luciojr.payment.producer.PaymentKafkaProducer;
import com.luciojr.payment.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Relay simples da transactional outbox. A entrega continua sendo
 * at-least-once: se o processo cair após publicar e antes de marcar como
 * publicado, o evento pode ser republicado; por isso o consumidor é
 * idempotente por estado do pagamento.
 */
@Service
public class OutboxRelayService {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayService.class);

    private final OutboxEventRepository repository;
    private final PaymentKafkaProducer producer;
    private final PaymentProperties properties;

    public OutboxRelayService(OutboxEventRepository repository,
                              PaymentKafkaProducer producer,
                              PaymentProperties properties) {
        this.repository = repository;
        this.producer = producer;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${payment.outbox.relay-delay:PT1S}")
    @Transactional
    public void publishPending() {
        PaymentProperties.Outbox config = properties.outbox();
        if (config != null && !config.relayEnabled()) {
            return;
        }
        int batchSize = config == null || config.batchSize() <= 0 ? 50 : Math.min(config.batchSize(), 200);
        List<OutboxEvent> pending = repository
                .findByStatusAndAvailableAtLessThanEqualOrderByCreatedAtAsc(
                        OutboxEvent.Status.PENDING, Instant.now(), PageRequest.of(0, batchSize));

        for (OutboxEvent event : pending) {
            try {
                producer.publish(event.getTopic(), event.getAggregateId(), event.getPayload())
                        .get(5, TimeUnit.SECONDS);
                event.markPublished();
                repository.save(event);
            } catch (Exception ex) {
                if (ex instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                int maxAttempts = config == null || config.maxAttempts() <= 0 ? 10 : config.maxAttempts();
                Duration initial = config == null || config.initialBackoff() == null
                        ? Duration.ofSeconds(1) : config.initialBackoff();
                long multiplier = 1L << Math.min(event.getAttempts(), 6);
                Duration backoff = initial.multipliedBy(multiplier);
                boolean exhausted = event.getAttempts() + 1 >= maxAttempts;
                event.markAttemptFailed(ex.getMessage(), Instant.now().plus(backoff), exhausted);
                repository.save(event);
                log.warn("[Outbox] Falha ao publicar eventId={} aggregateId={} tentativa={} exhausted={}",
                        event.getId(), event.getAggregateId(), event.getAttempts(), exhausted);
            }
        }
    }
}
