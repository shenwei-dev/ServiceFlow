package com.serviceflow.report;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.support.AbstractIntegrationTest;
import com.serviceflow.support.TestAuthHelper;
import com.serviceflow.support.TestHttp;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ReportIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void dashboardAggregatesVisibleWorkOrdersAndValidatesDays() throws Exception {
        createWorkOrder(login("cs01"));
        String manager = login("manager01");
        JsonNode dashboard = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/reports/dashboard?days=7", manager));
        assertThat(dashboard.path("days").asInt()).isEqualTo(7);
        assertThat(dashboard.path("totalWorkOrders").asLong()).isGreaterThan(0);
        assertThat(dashboard.path("openWorkOrders").asLong()
                + dashboard.path("closedWorkOrders").asLong())
                .isEqualTo(dashboard.path("totalWorkOrders").asLong());
        assertThat(dashboard.path("workOrdersByStatus")).isNotEmpty();
        assertThat(dashboard.path("dailyCreated")).hasSize(7);
        assertThat(dashboard.path("inventoryWarnings").asLong()).isGreaterThanOrEqualTo(0);

        JsonNode engineer = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/reports/dashboard?days=7", login("engineer-e01")));
        assertThat(engineer.path("totalWorkOrders").asLong())
                .isLessThanOrEqualTo(dashboard.path("totalWorkOrders").asLong());

        assertThat(getStatus("/api/v1/reports/dashboard?days=7", login("cs01"))).isEqualTo(200);
        ResponseEntity<String> invalid = TestHttp.get(restTemplate, objectMapper,
                "/api/v1/reports/dashboard?days=0", manager);
        assertThat(invalid.getStatusCode().value()).isEqualTo(400);
        assertThat(json(invalid).path("code").asText()).isEqualTo("SF_COMMON_400_001");
        ResponseEntity<String> tooLarge = TestHttp.get(restTemplate, objectMapper,
                "/api/v1/reports/dashboard?days=366", manager);
        assertThat(tooLarge.getStatusCode().value()).isEqualTo(400);
        assertThat(json(tooLarge).path("code").asText()).isEqualTo("SF_COMMON_400_001");
    }

    @Test
    void aiQualityRequiresEvaluationPermissionAndReturnsRealCounts() throws Exception {
        String manager = login("manager01");
        JsonNode quality = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/reports/ai-quality", manager));
        assertThat(quality.path("generatedAt").asText()).isNotBlank();
        assertThat(quality.path("analyses").isArray()).isTrue();
        assertThat(quality.path("knowledgeDocuments").asLong()).isGreaterThanOrEqualTo(0);
        assertThat(quality.path("latestEvaluations").isArray()).isTrue();

        assertThat(getStatus("/api/v1/reports/ai-quality", login("cs01"))).isEqualTo(403);
        assertThat(getStatus("/api/v1/reports/ai-quality", login("engineer-e01"))).isEqualTo(403);
        assertThat(getStatus("/api/v1/reports/ai-quality", login("admin"))).isEqualTo(200);
    }

    private void createWorkOrder(String token) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("customerId", 2001L);
        body.put("customerProductId", 4001L);
        body.put("rawDescription", "P9 报表演示：" + java.util.UUID.randomUUID());
        body.put("reportedFault", "设备故障");
        body.put("source", "PHONE");
        body.put("prioritySuggested", "P2");
        body.put("faultCategory", "PRINT_QUALITY");
        ResponseEntity<String> request = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests", token, body);
        assertThat(request.getStatusCode().value()).isEqualTo(200);
        long requestId = json(request).path("id").asLong();
        ResponseEntity<String> workOrder = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", token,
                Map.of("priorityConfirmed", "P2", "faultCategory", "PRINT_QUALITY"));
        assertThat(workOrder.getStatusCode().value()).isEqualTo(200);
    }

    private int getStatus(String path, String token) throws Exception {
        return TestHttp.get(restTemplate, objectMapper, path, token).getStatusCode().value();
    }

    private String login(String username) throws Exception {
        return TestAuthHelper.login(restTemplate, objectMapper, username, devPassword());
    }

    private JsonNode json(ResponseEntity<String> response) throws Exception {
        assertThat(response.getBody()).isNotBlank();
        return objectMapper.readTree(response.getBody());
    }
}