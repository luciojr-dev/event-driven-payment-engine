package com.luciojr.payment.service;

import com.luciojr.payment.config.PaymentProperties;
import com.luciojr.payment.domain.Payment;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * Gateway sintético para demonstração. Nenhuma adquirente real é chamada.
 * Os valores-gatilho só funcionam quando a simulação está habilitada.
 */
@Service
public class SimulatedGatewayService {

    public enum Outcome { APPROVED, INSUFFICIENT_FUNDS }

    private static final BigDecimal TIMEOUT_AMOUNT = new BigDecimal("999.99");
    private static final BigDecimal INSUFFICIENT_AMOUNT = new BigDecimal("404.00");

    private final PaymentProperties properties;

    public SimulatedGatewayService(PaymentProperties properties) {
        this.properties = properties;
    }

    public Outcome authorize(Payment payment) {
        boolean simulationEnabled = properties.simulation() != null && properties.simulation().enabled();
        if (!simulationEnabled) {
            return Outcome.APPROVED;
        }
        if (payment.getProcessingCycle() == 0
                && payment.getAmount().compareTo(TIMEOUT_AMOUNT) == 0) {
            throw new GatewayTimeoutException(
                    "Timeout sintético do gateway para o pagamento " + payment.getId());
        }
        if (payment.getAmount().compareTo(INSUFFICIENT_AMOUNT) == 0
                || payment.getCustomerId().toLowerCase().contains("insufficient")) {
            return Outcome.INSUFFICIENT_FUNDS;
        }
        return Outcome.APPROVED;
    }
}
