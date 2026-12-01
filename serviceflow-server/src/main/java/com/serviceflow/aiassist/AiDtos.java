package com.serviceflow.aiassist;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class AiDtos {

    private AiDtos() {
    }

    public record TriageRequest(
            @NotBlank(message = "rawDescription 不能为空") @Size(max = 2000) String rawDescription,
            @Size(max = 500) String reportedFault,
            @Size(max = 32) String source) {
    }

    public record KnowledgeRef(
            String citationId,
            String docNo,
            String title,
            Integer version,
            Integer chunkNo,
            String snippet,
            BigDecimal score) {
    }

    public record TriageResponse(
            String analysisNo,
            Long serviceRequestId,
            String source,
            String status,
            boolean aiEnabled,
            String suggestedFaultCategory,
            String suggestedPriority,
            BigDecimal confidence,
            List<String> missingFields,
            List<String> riskFlags,
            List<KnowledgeRef> knowledgeRefs,
            String explanation,
            boolean requiresHumanConfirmation,
            int latencyMs,
            String model) {
    }

    public record SummaryResponse(
            String analysisNo,
            Long workOrderId,
            String source,
            String status,
            boolean aiEnabled,
            String summary,
            List<String> keyFindings,
            List<String> pendingActions,
            List<String> riskFlags,
            List<KnowledgeRef> knowledgeRefs,
            int latencyMs,
            String model) {
    }

    public record CustomerReplyResponse(
            String analysisNo,
            Long workOrderId,
            String source,
            String status,
            boolean aiEnabled,
            String reply,
            boolean requiresHumanConfirmation,
            List<KnowledgeRef> knowledgeRefs,
            int latencyMs,
            String model) {
    }

    public record AnalysisResponse(
            Long id,
            String analysisNo,
            String analysisType,
            Long serviceRequestId,
            Long workOrderId,
            String source,
            String status,
            String model,
            BigDecimal confidence,
            String summary,
            int latencyMs,
            String createdBy,
            Instant createdAt) {
    }
}