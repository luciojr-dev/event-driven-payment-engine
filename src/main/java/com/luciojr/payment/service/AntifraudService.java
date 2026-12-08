package com.luciojr.payment.service;

import com.luciojr.payment.config.PaymentProperties;
import com.luciojr.payment.domain.Payment;
import com.luciojr.payment.repository.PaymentRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

/**
 * Regras determinísticas e explicáveis. Não é um modelo de risco real: em
 * produção, sinais de dispositivo, histórico, listas e provedor antifraude
 * substituiriam/complementariam estas regras.
 */
@Service
public class AntifraudService {

    public record Decision(boolean rejected, String code, String explanation) {
        static Decision approved() {
            return new Decision(false, "RULES_PASSED", "Nenhuma regra antifraude foi acionada.");
        }
    }

    private final PaymentRepository paymentRepository;
    private final PaymentProperties properties;

    public AntifraudService(PaymentRepository paymentRepository, PaymentProperties properties) {
        this.paymentRepository = paymentRepository;
        this.properties = properties;
    }

    public Decision evaluate(Payment payment) {
        BigDecimal limit = properties.antifraud() == null || properties.antifraud().amountLimit() == null
                ? new BigDecimal("5000.00")
                : properties.antifraud().amountLimit();
        if (payment.getAmount().compareTo(limit) > 0) {
            return new Decision(true, "AMOUNT_ABOVE_LIMIT",
                    "Valor acima do limite operacional configurado de R$ " + limit + ".");
        }

        int velocityLimit = properties.antifraud() == null ? 5 : properties.antifraud().velocityLimit();
        Duration window = properties.antifraud() == null || properties.antifraud().velocityWindow() == null
                ? Duration.ofMinutes(10)
                : properties.antifraud().velocityWindow();
        if (velocityLimit > 0) {
            long recent = paymentRepository.countByCustomerIdAndCreatedAtAfter(
                    payment.getCustomerId(), Instant.now().minus(window));
            // O pagamento atual já está persistido; por isso a comparação é estrita.
            if (recent > velocityLimit) {
                return new Decision(true, "VELOCITY_LIMIT",
                        "Quantidade de pagamentos do cliente excedeu " + velocityLimit
                                + " na janela de " + window.toMinutes() + " minutos.");
            }
        }
        return Decision.approved();
    }
}
