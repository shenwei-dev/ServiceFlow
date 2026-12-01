package com.serviceflow.knowledge;

import java.util.List;

public interface EmbeddingProvider {

    String name();

    int dimension();

    List<float[]> embed(List<String> texts);

    default float[] embedOne(String text) {
        List<float[]> values = embed(List.of(text));
        if (values.isEmpty()) {
            throw new IllegalStateException("embedding provider returned no vector");
        }
        return values.get(0);
    }
}