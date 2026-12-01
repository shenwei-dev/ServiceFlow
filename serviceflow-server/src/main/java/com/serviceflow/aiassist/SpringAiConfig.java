package com.serviceflow.aiassist;

import com.serviceflow.knowledge.KnowledgeAiProperties;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.retry.policy.SimpleRetryPolicy;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;






@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "serviceflow.ai", name = "enabled", havingValue = "true")
public class SpringAiConfig {

    private static final String DEFAULT_BASE_URL = "https://api.openai.com";
    private static final int CHAT_MAX_TOKENS = 700;
    private static final double CHAT_TEMPERATURE = 0.1;

    @Bean
    public OpenAiApi openAiApi(KnowledgeAiProperties properties) {
        String apiKey = properties.getApiKey() == null ? "" : properties.getApiKey().trim();
        if (!StringUtils.hasText(apiKey)) {
            throw new IllegalStateException(
                    "SF_AI_ENABLED=true requires SF_AI_API_KEY; disable AI or configure a key");
        }
        String baseUrl = normalizeBaseUrl(properties.getBaseUrl());
        RestClient.Builder restClientBuilder = RestClient.builder()
                .requestFactory(requestFactory(properties.getTimeoutSeconds()));

        OpenAiApi.Builder builder = OpenAiApi.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey)
                .restClientBuilder(restClientBuilder);
        
        
        
        if (baseUrl.endsWith("/v1")) {
            builder.completionsPath("/chat/completions").embeddingsPath("/embeddings");
        }
        return builder.build();
    }

    @Bean
    public OpenAiChatModel openAiChatModel(OpenAiApi openAiApi, KnowledgeAiProperties properties) {
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(properties.getChatModel())
                .temperature(CHAT_TEMPERATURE)
                .maxTokens(CHAT_MAX_TOKENS)
                .build();
        return OpenAiChatModel.builder()
                .openAiApi(openAiApi)
                .defaultOptions(options)
                .retryTemplate(noRetryTemplate())
                .build();
    }

    @Bean
    public EmbeddingModel embeddingModel(OpenAiApi openAiApi, KnowledgeAiProperties properties) {
        OpenAiEmbeddingOptions.Builder options = OpenAiEmbeddingOptions.builder()
                .model(properties.getEmbeddingModel());
        if (properties.getEmbeddingDimension() > 0) {
            options.dimensions(properties.getEmbeddingDimension());
        }
        return new OpenAiEmbeddingModel(
                openAiApi,
                MetadataMode.NONE,
                options.build(),
                noRetryTemplate(),
                ObservationRegistry.NOOP);
    }

    @Bean
    public ChatClient chatClient(OpenAiChatModel chatModel) {
        return ChatClient.create(chatModel);
    }

    private static SimpleClientHttpRequestFactory requestFactory(int timeoutSeconds) {
        int timeoutMillis = Math.max(1, timeoutSeconds) * 1000;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeoutMillis);
        factory.setReadTimeout(timeoutMillis);
        return factory;
    }

    private static RetryTemplate noRetryTemplate() {
        RetryTemplate retryTemplate = new RetryTemplate();
        retryTemplate.setRetryPolicy(new SimpleRetryPolicy(1));
        return retryTemplate;
    }

    private static String normalizeBaseUrl(String configured) {
        String baseUrl = StringUtils.hasText(configured) ? configured.trim() : DEFAULT_BASE_URL;
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        return baseUrl;
    }
}