package com.serviceflow.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class EvaluationDtos {

    private EvaluationDtos() {
    }

    public record DatasetSummary(
            Long id,
            String datasetKey,
            String name,
            String suiteType,
            String version,
            String description,
            Integer caseCount,
            String status,
            String createdBy,
            Instant createdAt) {
    }

    public record CaseView(
            Long id,
            String caseNo,
            String name,
            JsonNode input,
            JsonNode expected,
            String tags,
            Boolean enabled) {
    }

    public record DatasetDetail(
            Long id,
            String datasetKey,
            String name,
            String suiteType,
            String version,
            String description,
            Integer caseCount,
            String status,
            String createdBy,
            Instant createdAt,
            List<CaseView> cases) {
    }

    public record RunRequest(
            @NotBlank(message = "datasetKey 不能为空")
            @Size(max = 64, message = "datasetKey 最长 64 字符") String datasetKey) {
    }

    public record CaseResult(
            String caseNo,
            String caseName,
            String status,
            BigDecimal score,
            JsonNode expected,
            JsonNode actual,
            String detail,
            Integer latencyMs) {
    }

    public record RunSummary(
            String runNo,
            String datasetKey,
            String suiteType,
            String status,
            Integer totalCases,
            Integer passedCases,
            Integer failedCases,
            Integer errorCases,
            JsonNode metrics,
            String startedBy,
            Instant startedAt,
            Instant completedAt,
            Integer latencyMs,
            String errorMessage) {
    }

    public record RunDetail(
            String runNo,
            String datasetKey,
            String suiteType,
            String status,
            Integer totalCases,
            Integer passedCases,
            Integer failedCases,
            Integer errorCases,
            JsonNode metrics,
            String startedBy,
            Instant startedAt,
            Instant completedAt,
            Integer latencyMs,
            String errorMessage,
            List<CaseResult> results) {
    }
}