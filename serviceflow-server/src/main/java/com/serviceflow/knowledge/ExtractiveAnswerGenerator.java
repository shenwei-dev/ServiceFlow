package com.serviceflow.knowledge;

import java.util.List;





public class ExtractiveAnswerGenerator implements KnowledgeAnswerGenerator {

    private static final int MAX_SNIPPETS = 3;
    private static final int MAX_SNIPPET_CHARS = 320;

    @Override
    public AnswerResult generate(String question, List<KnowledgeDtos.SearchHit> hits) {
        StringBuilder answer = new StringBuilder("根据知识库检索结果：\n");
        int index = 1;
        for (KnowledgeDtos.SearchHit hit : hits.stream().limit(MAX_SNIPPETS).toList()) {
            String content = hit.content().replaceAll("\\s+", " ").trim();
            if (content.length() > MAX_SNIPPET_CHARS) {
                content = content.substring(0, MAX_SNIPPET_CHARS) + "...";
            }
            answer.append(index++).append(". ").append(content).append('\n');
        }
        answer.append("（以上为知识库原文摘录，未调用生成式模型。）");
        return new AnswerResult(answer.toString(), "EXTRACTIVE", "extractive-v1");
    }
}