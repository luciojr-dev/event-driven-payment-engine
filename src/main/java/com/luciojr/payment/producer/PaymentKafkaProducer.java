package com.luciojr.payment.producer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.luciojr.payment.config.KafkaConfig;
import com.luciojr.payment.event.PaymentDlqEvent;
import com.luciojr.payment.event.PaymentEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

@Component
public class PaymentKafkaProducer {

    private static final Logger log = LoggerFactory.getLogger(PaymentKafkaProducer.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    public PaymentKafkaProducer(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    public CompletableFuture<SendResult<String, String>> publish(String topic, String key, String payload) {
        return kafkaTemplate.send(topic, key, payload);
    }

    public void publishPaymentEvent(PaymentEvent event) {
        try {
            String json = objectMapper.writeValueAsString(event);
            publish(KafkaConfig.PAYMENTS_TOPIC, event.paymentId(), json)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("[KafkaProducer] Falha ao enviar evento paymentId={}: {}",
                                    event.paymentId(), ex.getMessage());
                        }
                    });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Falha ao serializar evento de pagamento", e);
        }
    }

    public void publishToDlq(PaymentDlqEvent dlqEvent) {
        try {
            String json = objectMapper.writeValueAsString(dlqEvent);
            publish(KafkaConfig.PAYMENTS_DLQ_TOPIC, dlqEvent.paymentId(), json)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("[KafkaProducer] Falha ao enviar DLQ paymentId={}: {}",
                                    dlqEvent.paymentId(), ex.getMessage());
                        }
                    });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Falha ao serializar evento DLQ", e);
        }
    }
}
