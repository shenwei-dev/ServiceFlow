package com.serviceflow.knowledge;

import java.util.List;

public interface KnowledgeVectorStore {

    void replaceDocument(long documentId, VectorMetadata metadata, List<ChunkVector> vectors);

    List<VectorMatch> search(float[] query, String embeddingModel, String docType, int limit);

    void deleteDocument(long documentId);

    record VectorMetadata(String docType, String regionCode, String category,
                          Long productModelId, String embeddingModel) {
    }

    record ChunkVector(long chunkId, float[] vector) {
    }

    record VectorMatch(long chunkId, long documentId, double score) {
    }
}