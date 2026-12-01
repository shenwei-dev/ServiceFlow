package com.serviceflow.aiassist;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.support.TestAuthHelper;
import com.serviceflow.support.TestHttp;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "serviceflow.ai.enabled=true",
        "serviceflow.ai.base-url=http://127.0.0.1:1",
        "serviceflow.ai.api-key=test-key",
        "serviceflow.ai.timeout-seconds=1"
})
@ActiveProfiles("test")
class AiAssistFallbackIntegrationTest {

    private static final String DB_NAME = "sf_p6_fallback_"
            + UUID.randomUUID().toString().replace("-", "");
    private static final String JWT_SECRET = UUID.randomUUID() + UUID.randomUUID().toString();
    private static final String DEV_PASSWORD = "fallback-" + UUID.randomUUID();

    @DynamicPropertySource
    static void fallbackProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () ->
                "jdbc:h2:mem:" + DB_NAME + ";MODE=LEGACY;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        registry.add("serviceflow.jwt.secret", () -> JWT_SECRET);
        registry.add("serviceflow.dev-user-password", () -> DEV_PASSWORD);
        registry.add("serviceflow.jwt.expiration-seconds", () -> "3600");
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void failedLlmFallsBackToRuleWithoutFailingRequest() throws Exception {
        String token = TestAuthHelper.login(restTemplate, objectMapper, "cs01", DEV_PASSWORD);
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/ai/triage", token, Map.of(
                        "rawDescription", "打印机冒烟有焦味，无法开机",
                        "reportedFault", "无法开机"));
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode triage = objectMapper.readTree(response.getBody());
        assertThat(triage.path("aiEnabled").asBoolean()).isTrue();
        assertThat(triage.path("source").asText()).isEqualTo("RULE");
        assertThat(triage.path("status").asText()).isEqualTo("FALLBACK");
        assertThat(triage.path("suggestedFaultCategory").asText()).isEqualTo("POWER_FAILURE");
        assertThat(triage.path("suggestedPriority").asText()).isEqualTo("P1");

        long requestId = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests", token, Map.of(
                        "customerId", 2001L,
                        "customerProductId", 4001L,
                        "rawDescription", "打印机打印出现纵向黑带，影响交付",
                        "reportedFault", "打印黑带",
                        "source", "PHONE",
                        "prioritySuggested", "P2",
                        "faultCategory", "PRINT_QUALITY"))).path("id").asLong();
        JsonNode workOrder = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", token, Map.of(
                        "priorityConfirmed", "P2",
                        "faultCategory", "PRINT_QUALITY")));
        long workOrderId = workOrder.path("id").asLong();
        String workOrderNo = workOrder.path("workOrderNo").asText();

        JsonNode summary = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/ai/work-orders/" + workOrderId + "/summary", token, null));
        assertThat(summary.path("source").asText()).isEqualTo("RULE");
        assertThat(summary.path("status").asText()).isEqualTo("FALLBACK");
        assertThat(summary.path("aiEnabled").asBoolean()).isTrue();
        assertThat(summary.path("summary").asText()).contains(workOrderNo);

        JsonNode reply = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/ai/work-orders/" + workOrderId + "/customer-reply", token, null));
        assertThat(reply.path("source").asText()).isEqualTo("RULE");
        assertThat(reply.path("status").asText()).isEqualTo("FALLBACK");
        assertThat(reply.path("aiEnabled").asBoolean()).isTrue();
        assertThat(reply.path("reply").asText()).contains(workOrderNo);
    }

    private JsonNode json(ResponseEntity<String> response) throws Exception {
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isNotBlank();
        return objectMapper.readTree(response.getBody());
    }
}