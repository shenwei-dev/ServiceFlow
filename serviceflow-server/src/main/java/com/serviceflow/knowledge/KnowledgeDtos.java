package com.serviceflow.knowledge;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class KnowledgeDtos {

    private KnowledgeDtos() {
    }

    public record CreateDocumentRequest(
            @Size(max = 64, message = "docNo 最长 64 字符") String docNo,
            @NotBlank(message = "title 不能为空") @Size(max = 300) String title,
            @NotBlank(message = "docType 不能为空") String docType,
            @Size(max = 32) String sourceType,
            @NotBlank(message = "content 不能为空") @Size(max = 200000) String content,
            @Size(max = 1000) String summary,
            @Size(max = 32) String regionCode,
            @Size(max = 64) String category,
            Long productModelId) {
    }

    public record DocumentResponse(
            Long id,
            String docNo,
            Integer version,
            String title,
            String docType,
            String sourceType,
            String status,
            Boolean current,
            Integer chunkCount,
            String embeddingModel,
            Integer embeddingDimension,
            String regionCode,
            String category,
            Long productModelId,
            String summary,
            String contentHash,
            String createdBy,
            Instant createdAt,
            Instant indexedAt,
            String errorMessage,
            boolean idempotent) {
    }

    public record ChunkResponse(
            Long id,
            Integer chunkNo,
            String heading,
            String content,
            Integer charCount,
            Integer startOffset,
            Integer endOffset) {
    }

    public record SearchRequest(
            @NotBlank(message = "query 不能为空") @Size(max = 2000) String query,
            @Min(1) @Max(20) Integer topK,
            String docType) {
    }

    public record SearchHit(
            String citationId,
            Long chunkId,
            Long documentId,
            String docNo,
            Integer version,
            String title,
            String docType,
            Integer chunkNo,
            String heading,
            String content,
            BigDecimal score) {
    }

    public record SearchResponse(String query, int topK, List<SearchHit> results) {
    }

    public record AskRequest(
            @NotBlank(message = "question 不能为空") @Size(max = 2000) String question,
            @Min(1) @Max(20) Integer topK,
            String docType) {
    }

    public record Citation(
            String citationId,
            Long documentId,
            String docNo,
            Integer version,
            String title,
            String docType,
            Integer chunkNo,
            String heading,
            String snippet,
            BigDecimal score) {
    }

    public record AskResponse(
            String queryNo,
            String question,
            String answer,
            String mode,
            boolean aiEnabled,
            boolean refused,
            List<Citation> citations,
            int latencyMs) {
    }

    public record QueryLogResponse(
            Long id,
            String queryNo,
            String username,
            String question,
            String mode,
            String answer,
            Integer citationCount,
            BigDecimal topScore,
            Boolean refused,
            Integer latencyMs,
            Instant createdAt) {
    }
}