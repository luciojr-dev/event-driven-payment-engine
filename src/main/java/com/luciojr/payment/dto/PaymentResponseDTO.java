package com.luciojr.payment.dto;

import com.luciojr.payment.domain.Payment;
import com.luciojr.payment.domain.PaymentMethod;
import com.luciojr.payment.domain.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentResponseDTO(
        String paymentId,
        String customerId,
        BigDecimal amount,
        String currency,
        PaymentMethod paymentMethod,
        PaymentStatus status,
        String maskedCard,
        String statusReason,
        String decisionCode,
        int retryCount,
        int processingCycle,
        Instant createdAt,
        Instant updatedAt,
        String message
) {
    public static PaymentResponseDTO fromEntity(Payment payment, String message) {
        return new PaymentResponseDTO(
                payment.getId(),
                payment.getCustomerId(),
                payment.getAmount(),
                payment.getCurrency(),
                payment.getPaymentMethod(),
                payment.getStatus(),
                payment.getMaskedCard(),
                payment.getStatusReason(),
                payment.getDecisionCode(),
                payment.getRetryCount(),
                payment.getProcessingCycle(),
                payment.getCreatedAt(),
                payment.getUpdatedAt(),
                message
        );
    }
}
