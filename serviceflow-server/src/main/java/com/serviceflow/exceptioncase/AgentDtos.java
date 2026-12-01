package com.serviceflow.exceptioncase;

import com.serviceflow.aiassist.AiDtos;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public final class AgentDtos {

    private AgentDtos() {
    }

    public record ExceptionCaseRow(
            Long id,
            String exceptionNo,
            Long workOrderId,
            String exceptionType,
            String triggerReason,
            String status,
            String severity,
            Long agentRunId,
            String humanConclusion,
            String closeReason,
            String latestRunStatus,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
    }

    public record ExceptionCaseDetail(
            Long id,
            String exceptionNo,
            Long workOrderId,
            String exceptionType,
            String triggerReason,
            String status,
            String severity,
            Long agentRunId,
            String humanConclusion,
            String closeReason,
            Map<String, Object> context,
            String acknowledgedBy,
            LocalDateTime acknowledgedAt,
            String closedBy,
            LocalDateTime closedAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            AgentRunResponse latestRun) {
    }

    public record AgentRunResponse(
            Long id,
            String runNo,
            Long exceptionCaseId,
            Long workOrderId,
            String status,
            int stepCount,
            int maxSteps,
            String conclusion,
            String recommendation,
            List<String> recommendedActions,
            List<String> missingInformation,
            List<AiDtos.KnowledgeRef> knowledgeRefs,
            BigDecimal confidence,
            String riskLevel,
            String model,
            String errorMessage,
            LocalDateTime startedAt,
            LocalDateTime finishedAt,
            List<AgentStepResponse> steps) {
    }

    public record AgentStepResponse(
            int stepNo,
            String toolName,
            String status,
            String summary,
            Object input,
            Object output,
            int latencyMs) {
    }

    public record CloseRequest(
            @NotBlank @Size(max = 1000) String conclusion,
            @Size(max = 1000) String closeReason) {
    }
}