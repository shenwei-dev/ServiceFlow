package com.serviceflow.workflow;

import jakarta.validation.constraints.NotBlank;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class WorkflowDtos {

    private WorkflowDtos() {
    }

    public record ApprovalTaskResponse(
            String taskId, String approvalNo, String businessType, String businessNo,
            Integer quoteVersion, BigDecimal payableAmount, String processInstanceId,
            String status, String submittedBy, Instant createdAt) {
    }

    public record DecisionRequest(@NotBlank String action, String comment) {
    }

    public record DecisionResponse(
            String approvalNo, String taskId, String status, String businessNo,
            Integer quoteVersion, String decidedBy, String comment, String callbackStatus) {
    }

    public record ApprovalHistoryResponse(
            Long id, String action, String actionBy, String comment,
            Integer quoteVersion, Instant createdAt) {
    }

    public record CallbackRetryResponse(String callbackKey, String status, String message) {
    }
}