package com.serviceflow.knowledge;

import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.stream.Collectors;

public class SpringAiAnswerGenerator implements KnowledgeAnswerGenerator {

    private static final Logger log = LoggerFactory.getLogger(SpringAiAnswerGenerator.class);
    private static final double ANSWER_TEMPERATURE = 0.2;
    private static final int ANSWER_MAX_TOKENS = 600;

    private final ChatClient chatClient;
    private final KnowledgeAiProperties properties;

    public SpringAiAnswerGenerator(ChatClient chatClient, KnowledgeAiProperties properties) {
        this.chatClient = chatClient;
        this.properties = properties;
    }

    @Override
    public AnswerResult generate(String question, List<KnowledgeDtos.SearchHit> hits) {
        String evidence = hits.stream()
                .map(hit -> "[%s] %s%n%s".formatted(hit.docNo(),
                        StringUtils.hasText(hit.heading()) ? hit.heading() : "正文", hit.content()))
                .collect(Collectors.joining("\n\n"));
        String system = """
                你是 ServiceFlow 的售后维修知识助手。只能依据给定的知识片段回答；
                不得编造产品、政策、价格或维修步骤。资料不足时明确说明“资料不足，无法确认”。
                回答简洁、分点，保留关键文档号。""";
        String user = "问题：\n" + question + "\n\n知识片段：\n" + evidence;

        String content;
        try {
            content = chatClient.prompt()
                    .system(system)
                    .user(user)
                    .options(OpenAiChatOptions.builder()
                            .model(properties.getChatModel())
                            .temperature(ANSWER_TEMPERATURE)
                            .maxTokens(ANSWER_MAX_TOKENS)
                            .build())
                    .call()
                    .content();
        } catch (RuntimeException ex) {
            log.warn("Spring AI knowledge answer failed model={} reason={}",
                    properties.getChatModel(), ex.getMessage());
            throw new ServiceFlowException(ErrorCode.AI_UNAVAILABLE,
                    "Spring AI chat unavailable: " + ex.getMessage());
        }
        if (!StringUtils.hasText(content)) {
            throw new ServiceFlowException(ErrorCode.AI_UNAVAILABLE,
                    "Spring AI chat returned an empty answer");
        }
        return new AnswerResult(content.trim(), "LLM", "spring-ai:" + properties.getChatModel());
    }
}