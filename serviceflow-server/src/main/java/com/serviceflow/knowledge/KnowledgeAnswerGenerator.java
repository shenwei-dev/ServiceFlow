package com.serviceflow.knowledge;

import java.util.List;

public interface KnowledgeAnswerGenerator {

    AnswerResult generate(String question, List<KnowledgeDtos.SearchHit> hits);

    record AnswerResult(String text, String mode, String model) {
    }
}