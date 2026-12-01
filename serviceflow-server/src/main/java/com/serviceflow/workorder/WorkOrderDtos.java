package com.serviceflow.workorder;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.Map;

public final class WorkOrderDtos {

    private WorkOrderDtos() {
    }

    public record CancelRequest(@NotBlank @Size(max = 500) String reason) {
    }

    public record Response(
            Long id,
            String workOrderNo,
            Long serviceRequestId,
            Long customerId,
            Long customerProductId,
            Map<String, Object> customerSnapshot,
            Map<String, Object> productSnapshot,
            String contactName,
            String contactPhone,
            String address,
            String faultCategory,
            String faultDescription,
            String priority,
            String status,
            String warrantyStatus,
            String warrantyBasis,
            Long currentEngineerId,
            String regionCode,
            Long parentWorkOrderId,
            Integer reworkCount,
            String exceptionFlags,
            Integer version,
            Instant submittedAt,
            Instant firstRespondedAt,
            Instant repairCompletedAt,
            Instant closedAt,
            Instant cancelledAt,
            String cancelReason,
            Instant createdAt,
            Instant updatedAt) {
    }

    public record StatusHistoryResponse(
            Long id,
            String fromStatus,
            String toStatus,
            String action,
            String reason,
            String operator,
            String relatedId,
            String traceId,
            Instant createdAt) {
    }

    public record TimelineEntry(
            String type,
            Instant occurredAt,
            String title,
            String detail,
            String actor,
            String fromStatus,
            String toStatus,
            String relatedId,
            String traceId) {
    }
}
