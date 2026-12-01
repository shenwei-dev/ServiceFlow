package com.serviceflow.aiassist;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.support.TestAuthHelper;
import com.serviceflow.support.TestHttp;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "serviceflow.ai.enabled=true",
        "serviceflow.ai.api-key=test-key",
        "serviceflow.ai.chat-model=test-chat",
        "serviceflow.ai.timeout-seconds=2"
})
@ActiveProfiles("test")
class SpringAiTriageIntegrationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String DB_NAME = "sf_spring_ai_" + UUID.randomUUID().toString().replace("-", "");
    private static final String JWT_SECRET = UUID.randomUUID() + UUID.randomUUID().toString();
    private static final String DEV_PASSWORD = "spring-ai-" + UUID.randomUUID();
    private static final AtomicInteger CHAT_CALLS = new AtomicInteger();
    private static final HttpServer SERVER;
    private static final String BASE_URL;

    static {
        try {
            SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            SERVER.createContext("/v1/chat/completions", exchange -> {
                CHAT_CALLS.incrementAndGet();
                String content = """
                        {"category":"POWER_FAILURE","priority":"P1","confidence":0.93,"reason":"Spring AI mock"}
                        """;
                String response = """
                        {"id":"chatcmpl-triage","object":"chat.completion","created":1,"model":"test-chat",
                         "choices":[{"index":0,"message":{"role":"assistant","content":%s},
                         "finish_reason":"stop"}],"usage":{"prompt_tokens":3,"completion_tokens":4,"total_tokens":7}}
                        """.formatted(MAPPER.writeValueAsString(content));
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            SERVER.setExecutor(Executors.newCachedThreadPool());
            SERVER.start();
            BASE_URL = "http://127.0.0.1:" + SERVER.getAddress().getPort();
        } catch (IOException ex) {
            throw new IllegalStateException("cannot start Spring AI stub", ex);
        }
    }

    @DynamicPropertySource
    static void springAiProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () ->
                "jdbc:h2:mem:" + DB_NAME + ";MODE=LEGACY;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        registry.add("serviceflow.jwt.secret", () -> JWT_SECRET);
        registry.add("serviceflow.dev-user-password", () -> DEV_PASSWORD);
        registry.add("serviceflow.jwt.expiration-seconds", () -> "3600");
        registry.add("serviceflow.ai.base-url", () -> BASE_URL);
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void triageUsesSpringAiChatClientAndKeepsHumanConfirmation() throws Exception {
        String token = TestAuthHelper.login(restTemplate, objectMapper, "cs01", DEV_PASSWORD);
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/ai/triage", token, Map.of(
                        "rawDescription", "打印机冒烟有焦味，无法开机",
                        "reportedFault", "无法开机"));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode body = json(response);
        assertThat(body.path("source").asText()).isEqualTo("LLM");
        assertThat(body.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(body.path("model").asText()).isEqualTo("spring-ai:test-chat");
        assertThat(body.path("suggestedFaultCategory").asText()).isEqualTo("POWER_FAILURE");
        assertThat(body.path("suggestedPriority").asText()).isEqualTo("P1");
        assertThat(body.path("requiresHumanConfirmation").asBoolean()).isTrue();
        assertThat(CHAT_CALLS.get()).isGreaterThanOrEqualTo(1);
    }

    private JsonNode json(ResponseEntity<String> response) throws Exception {
        return objectMapper.readTree(response.getBody());
    }
}