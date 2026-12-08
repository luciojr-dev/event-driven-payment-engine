package com.luciojr.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

/**
 * Configuração operacional do motor. Valores sensíveis devem vir de variáveis
 * de ambiente; nenhum segredo é embutido no código.
 */
@ConfigurationProperties(prefix = "payment")
public record PaymentProperties(
        Security security,
        Simulation simulation,
        Antifraud antifraud,
        Outbox outbox,
        Cors cors
) {
    public record Security(String apiKey, String operatorKey, boolean allowUnauthenticated) {
    }

    public record Simulation(boolean enabled) {
    }

    public record Antifraud(BigDecimal amountLimit, int velocityLimit, Duration velocityWindow) {
    }

    public record Outbox(boolean relayEnabled, int batchSize, int maxAttempts, Duration initialBackoff) {
    }

    public record Cors(List<String> allowedOrigins) {
    }
}
