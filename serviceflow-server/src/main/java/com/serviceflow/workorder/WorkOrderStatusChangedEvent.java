package com.serviceflow.workorder;


public record WorkOrderStatusChangedEvent(
        Long workOrderId,
        String workOrderNo,
        String fromStatus,
        String toStatus,
        String action,
        String reason,
        String operator,
        String traceId) {
}
