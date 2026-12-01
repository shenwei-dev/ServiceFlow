package com.serviceflow.dispatch;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class DispatchDtos {

    private DispatchDtos() {
    }

    public record CandidateResponse(
            Long engineerId,
            String engineerNo,
            String engineerName,
            String regionCode,
            String skillLevel,
            Boolean certified,
            Integer activeOrderCount,
            Integer maxActiveOrders,
            int score,
            List<String> reasons) {
    }

    public record DispatchRequest(
            @NotBlank @Size(max = 16) String mode,
            Long engineerId,
            @Size(max = 500) String reason) {
    }

    public record DispatchResult(
            boolean dispatched,
            Long workOrderId,
            String workOrderNo,
            String workOrderStatus,
            Long assignmentId,
            Long engineerId,
            String exceptionNo,
            String exceptionType,
            List<CandidateResponse> candidates) {
    }

    public record AssignmentResponse(
            Long id,
            Long workOrderId,
            Long engineerId,
            String dispatchMode,
            String status,
            String dispatchedBy,
            String rejectReason,
            String candidateSnapshotJson,
            Instant startedAt,
            Instant endedAt) {
    }

    public record RejectRequest(@NotBlank @Size(max = 500) String reason) {
    }

    public record ReassignRequest(
            @NotNull Long engineerId,
            @Size(max = 500) String reason) {
    }
}
