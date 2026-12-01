package com.serviceflow.knowledge;

import com.serviceflow.aiassist.SpringAiConfig;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.api.OpenAiApi;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class SpringAiAdaptersTest {

    private static final AtomicReference<String> CHAT_AUTH = new AtomicReference<>();
    private static final AtomicReference<String> CHAT_BODY = new AtomicReference<>();
    private static final AtomicReference<String> EMBEDDING_AUTH = new AtomicReference<>();
    private static final AtomicReference<String> EMBEDDING_BODY = new AtomicReference<>();
    private static HttpServer server;
    private static String baseUrl;

    @BeforeAll
    static void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            CHAT_AUTH.set(exchange.getRequestHeaders().getFirst("Authorization"));
            CHAT_BODY.set(readBody(exchange));
            respond(exchange, """
                    {"id":"chatcmpl-test","object":"chat.completion","created":1,"model":"test-chat",
                     "choices":[{"index":0,"message":{"role":"assistant","content":"Spring AI answer"},
                     "finish_reason":"stop"}],"usage":{"prompt_tokens":3,"completion_tokens":4,"total_tokens":7}}
                    """);
        });
        server.createContext("/v1/embeddings", exchange -> {
            EMBEDDING_AUTH.set(exchange.getRequestHeaders().getFirst("Authorization"));
            EMBEDDING_BODY.set(readBody(exchange));
            respond(exchange, """
                    {"object":"list","data":[{"object":"embedding","index":0,"embedding":[0.1,0.2,0.3]}],
                     "model":"test-embed","usage":{"prompt_tokens":1,"total_tokens":1}}
                    """);
        });
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterAll
    static void stopStub() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void chatAnswerAndEmbeddingUseSpringAiOpenAiProtocol() {
        KnowledgeAiProperties properties = properties();

        SpringAiConfig config = new SpringAiConfig();
        OpenAiApi api = config.openAiApi(properties);
        OpenAiChatModel chatModel = config.openAiChatModel(api, properties);
        ChatClient chatClient = config.chatClient(chatModel);
        EmbeddingModel embeddingModel = config.embeddingModel(api, properties);

        String answer = chatClient.prompt()
                .system("只有依据知识回答")
                .user("定影组件怎么换？")
                .call()
                .content();
        assertThat(answer).isEqualTo("Spring AI answer");
        assertThat(CHAT_AUTH.get()).isEqualTo("Bearer test-key");
        assertThat(CHAT_BODY.get()).contains("\"model\":\"test-chat\"");
        assertThat(CHAT_BODY.get()).contains("定影组件怎么换");

        SpringAiAnswerGenerator generator = new SpringAiAnswerGenerator(chatClient, properties);
        KnowledgeAnswerGenerator.AnswerResult generated = generator.generate("定影组件怎么换？",
                List.of(new KnowledgeDtos.SearchHit("c1", 1L, 2L, "KD-001", 1, "定影组件",
                        "MANUAL", 1, "更换步骤", "关闭电源后拆卸定影组件。", new BigDecimal("0.91"))));
        assertThat(generated.text()).isEqualTo("Spring AI answer");
        assertThat(generated.mode()).isEqualTo("LLM");
        assertThat(generated.model()).isEqualTo("spring-ai:test-chat");

        SpringAiEmbeddingProvider provider = new SpringAiEmbeddingProvider(embeddingModel, properties);
        List<float[]> vectors = provider.embed(List.of("定影组件"));
        assertThat(vectors).hasSize(1);
        assertThat(vectors.get(0)).containsExactly(0.1f, 0.2f, 0.3f);
        assertThat(provider.name()).isEqualTo("spring-ai:test-embed");
        assertThat(EMBEDDING_AUTH.get()).isEqualTo("Bearer test-key");
        assertThat(EMBEDDING_BODY.get()).contains("\"model\":\"test-embed\"");
        assertThat(EMBEDDING_BODY.get()).contains("\"dimensions\":3");
    }

    private static KnowledgeAiProperties properties() {
        KnowledgeAiProperties properties = new KnowledgeAiProperties();
        properties.setEnabled(true);
        properties.setBaseUrl(baseUrl);
        properties.setApiKey("test-key");
        properties.setChatModel("test-chat");
        properties.setEmbeddingModel("test-embed");
        properties.setEmbeddingDimension(3);
        properties.setTimeoutSeconds(2);
        return properties;
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void respond(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}