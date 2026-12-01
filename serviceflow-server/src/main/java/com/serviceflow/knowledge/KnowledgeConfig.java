package com.serviceflow.knowledge;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class KnowledgeConfig {

    @Bean
    @ConditionalOnProperty(prefix = "serviceflow.ai", name = "embedding-provider",
            havingValue = "hash", matchIfMissing = true)
    public EmbeddingProvider hashEmbeddingProvider(KnowledgeAiProperties properties) {
        return new HashEmbeddingProvider(properties.getEmbeddingDimension());
    }

    @Bean
    @ConditionalOnProperty(prefix = "serviceflow.ai", name = "embedding-provider",
            havingValue = "openai")
    public EmbeddingProvider springAiEmbeddingProvider(EmbeddingModel embeddingModel,
                                                       KnowledgeAiProperties properties) {
        return new SpringAiEmbeddingProvider(embeddingModel, properties);
    }

    @Bean
    @ConditionalOnProperty(prefix = "serviceflow.ai", name = "answer-generator",
            havingValue = "extractive", matchIfMissing = true)
    public KnowledgeAnswerGenerator extractiveAnswerGenerator() {
        return new ExtractiveAnswerGenerator();
    }

    @Bean
    @ConditionalOnProperty(prefix = "serviceflow.ai", name = "answer-generator",
            havingValue = "openai")
    public KnowledgeAnswerGenerator springAiAnswerGenerator(ChatClient chatClient,
                                                            KnowledgeAiProperties properties) {
        return new SpringAiAnswerGenerator(chatClient, properties);
    }

    @Bean
    @ConditionalOnProperty(prefix = "serviceflow.knowledge", name = "vector-store",
            havingValue = "inmemory")
    public KnowledgeVectorStore inMemoryKnowledgeVectorStore() {
        return new InMemoryKnowledgeVectorStore();
    }

    @Bean
    @ConditionalOnProperty(prefix = "serviceflow.knowledge", name = "vector-store",
            havingValue = "pgvector", matchIfMissing = true)
    public KnowledgeVectorStore pgVectorStore(KnowledgeProperties properties) {
        return new PgVectorStore(properties);
    }
}