package com.serviceflow.knowledge;

import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;

import java.util.List;

public class SpringAiEmbeddingProvider implements EmbeddingProvider {

    private static final Logger log = LoggerFactory.getLogger(SpringAiEmbeddingProvider.class);

    private final EmbeddingModel embeddingModel;
    private final KnowledgeAiProperties properties;

    public SpringAiEmbeddingProvider(EmbeddingModel embeddingModel, KnowledgeAiProperties properties) {
        this.embeddingModel = embeddingModel;
        this.properties = properties;
    }

    @Override
    public String name() {
        return "spring-ai:" + properties.getEmbeddingModel();
    }

    @Override
    public int dimension() {
        return properties.getEmbeddingDimension();
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        try {
            List<float[]> vectors = embeddingModel.embed(texts);
            if (vectors.size() != texts.size()) {
                throw new IllegalStateException(
                        "Spring AI embedding count mismatch: expected " + texts.size() + " but got " + vectors.size());
            }
            int dimension = dimension();
            for (float[] vector : vectors) {
                if (vector == null || (dimension > 0 && vector.length != dimension)) {
                    throw new IllegalStateException(
                            "Spring AI embedding dimension mismatch: expected " + dimension
                                    + " but got " + (vector == null ? 0 : vector.length));
                }
            }
            return vectors;
        } catch (RuntimeException ex) {
            log.warn("Spring AI embedding call failed model={} reason={}",
                    properties.getEmbeddingModel(), ex.getMessage());
            throw new ServiceFlowException(ErrorCode.AI_UNAVAILABLE,
                    "Spring AI embedding unavailable: " + ex.getMessage());
        }
    }
}