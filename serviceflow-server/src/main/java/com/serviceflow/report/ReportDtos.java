package com.serviceflow.report;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;

public final class ReportDtos {

    private ReportDtos() {
    }

    public record NameCount(String name, long count) {
    }

    public record TrendPoint(String date, long count) {
    }

    public record DashboardResponse(
            Instant generatedAt,
            int days,
            long totalWorkOrders,
            long openWorkOrders,
            long closedWorkOrders,
            long openExceptions,
            long slaBreached,
            long inventoryWarnings,
            List<NameCount> workOrdersByStatus,
            List<NameCount> workOrdersByPriority,
            List<NameCount> workOrdersByRegion,
            List<NameCount> exceptionsByType,
            List<NameCount> exceptionsByStatus,
            List<NameCount> slaResponseByStatus,
            List<NameCount> slaResolutionByStatus,
            List<TrendPoint> dailyCreated) {
    }

    public record AiAnalysisStat(
            String analysisType,
            long total,
            long success,
            long fallback,
            long error) {
    }

    public record EvalSummary(
            String runNo,
            String datasetKey,
            String suiteType,
            String status,
            int passedCases,
            int totalCases,
            double passRate,
            JsonNode metrics,
            Instant completedAt) {
    }

    public record AiQualityResponse(
            Instant generatedAt,
            List<AiAnalysisStat> analyses,
            long knowledgeDocuments,
            long indexedDocuments,
            long knowledgeQueries,
            long refusedQueries,
            List<EvalSummary> latestEvaluations) {
    }
}