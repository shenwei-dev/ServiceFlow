package com.serviceflow.knowledge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;


public class InMemoryKnowledgeVectorStore implements KnowledgeVectorStore {

    private final Map<Long, Entry> entries = new ConcurrentHashMap<>();

    @Override
    public synchronized void replaceDocument(long documentId, VectorMetadata metadata,
                                             List<ChunkVector> vectors) {
        entries.entrySet().removeIf(item -> item.getValue().documentId() == documentId);
        for (ChunkVector vector : vectors) {
            entries.put(vector.chunkId(), new Entry(vector.chunkId(), documentId,
                    metadata, vector.vector()));
        }
    }

    @Override
    public synchronized List<VectorMatch> search(float[] query, String embeddingModel,
                                                 String docType, int limit) {
        List<VectorMatch> matches = new ArrayList<>();
        for (Entry entry : entries.values()) {
            if (!entry.metadata().embeddingModel().equals(embeddingModel)) {
                continue;
            }
            if (docType != null && !docType.equals(entry.metadata().docType())) {
                continue;
            }
            matches.add(new VectorMatch(entry.chunkId(), entry.documentId(),
                    cosine(query, entry.vector())));
        }
        return matches.stream()
                .sorted(Comparator.comparingDouble(VectorMatch::score).reversed())
                .limit(Math.max(1, limit))
                .toList();
    }

    @Override
    public synchronized void deleteDocument(long documentId) {
        entries.entrySet().removeIf(item -> item.getValue().documentId() == documentId);
    }

    private static double cosine(float[] left, float[] right) {
        int length = Math.min(left.length, right.length);
        double dot = 0.0;
        double leftNorm = 0.0;
        double rightNorm = 0.0;
        for (int i = 0; i < length; i++) {
            dot += left[i] * right[i];
            leftNorm += left[i] * left[i];
            rightNorm += right[i] * right[i];
        }
        if (leftNorm == 0.0 || rightNorm == 0.0) {
            return 0.0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }

    private record Entry(long chunkId, long documentId, VectorMetadata metadata, float[] vector) {
    }
}