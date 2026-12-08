package com.luciojr.payment.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

public record ReconciliationSummaryDTO(
        Instant generatedAt,
        Map<String, Long> paymentsByStatus,
        BigDecimal approvedAmount,
        long openDlqRecords,
        long pendingOutboxEvents,
        long failedOutboxEvents,
        long stuckProcessingPayments,
        String note
) {
}
