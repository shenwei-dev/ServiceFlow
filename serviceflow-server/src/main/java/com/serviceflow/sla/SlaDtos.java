package com.serviceflow.sla;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class SlaDtos {

    private SlaDtos() {
    }

    public record SlaResponse(
            Long id,
            Long workOrderId,
            String priority,
            Instant responseDueAt,
            Instant resolutionDueAt,
            Instant firstRespondedAt,
            Instant resolvedAt,
            String responseStatus,
            String resolutionStatus,
            Long pausedDurationSeconds,
            Instant pauseStartedAt,
            String pauseReason,
            String pauseType,
            Integer lastEscalationLevel,
            Instant lastNotifiedAt,
            Integer version) {
    }

    public record PauseRequest(
            @NotBlank @Size(max = 32) String pauseType,
            @NotBlank @Size(max = 500) String reason) {
    }

    public record ResumeRequest(@Size(max = 500) String reason) {
    }

    public record SlaEventResponse(
            Long id,
            String eventType,
            String reason,
            Instant oldDueAt,
            Instant newDueAt,
            String operator,
            String eventKey,
            Instant createdAt) {
    }

    public record ScanResult(
            int scanned,
            int responseBreached,
            int resolutionBreached,
            int escalations,
            int duplicatesSkipped) {
    }
}
