package com.luciojr.payment.dto;

import com.luciojr.payment.domain.DlqRecord;

import java.time.Instant;

public record DlqRecordDTO(
        Long id,
        String paymentId,
        String reason,
        String payload,
        int retryCount,
        String status,
        int replayCount,
        Instant createdAt,
        Instant lastReplayAt,
        String lastReplayBy,
        String lastReplayReason
) {
    public static DlqRecordDTO fromEntity(DlqRecord record) {
        return new DlqRecordDTO(
                record.getId(), record.getPaymentId(), record.getReason(), record.getPayload(),
                record.getRetryCount(), record.getStatus(), record.getReplayCount(), record.getCreatedAt(),
                record.getLastReplayAt(), record.getLastReplayBy(), record.getLastReplayReason());
    }
}
