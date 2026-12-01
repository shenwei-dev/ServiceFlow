package com.serviceflow.exceptioncase;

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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class P7AgentIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void noEngineerExceptionRunsBoundedAgentAndHumanCloses() throws Exception {
        String cs = login("cs01");
        long workOrderId = createWorkOrder(cs, 2004L, 4008L, "P2", "OTHER");

        String dispatcher = login("dispatcher-north");
        JsonNode dispatch = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/dispatch", dispatcher,
                Map.of("mode", "AUTO")));
        assertThat(dispatch.path("dispatched").asBoolean()).isFalse();
        assertThat(dispatch.path("exceptionType").asText()).isEqualTo("NO_AVAILABLE_ENGINEER");

        JsonNode exceptionCase = findCase(workOrderId, "NO_AVAILABLE_ENGINEER", cs);
        long caseId = exceptionCase.path("id").asLong();

        String manager = login("manager01");
        ResponseEntity<String> runResponse = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/exceptions/" + caseId + "/agent-runs", manager, null);
        assertThat(runResponse.getStatusCode().value()).isEqualTo(200);
        JsonNode run = json(runResponse);
        assertThat(run.path("status").asText()).isIn("COMPLETED", "DEGRADED");
        assertThat(run.path("stepCount").asInt()).isBetween(1, 6);
        assertThat(run.path("steps")).hasSize(run.path("stepCount").asInt());
        assertThat(run.path("steps").findValuesAsText("toolName"))
                .contains("WORK_ORDER", "SLA", "ENGINEER_CANDIDATES", "KNOWLEDGE_SEARCH");
        assertThat(run.path("conclusion").asText()).isNotBlank();
        assertThat(run.path("recommendation").asText()).isNotBlank();

        JsonNode detail = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/exceptions/" + caseId, manager));
        assertThat(detail.path("status").asText()).isEqualTo("OPEN");
        assertThat(detail.path("agentRunId").asLong()).isEqualTo(run.path("id").asLong());
        assertThat(detail.path("latestRun").path("id").asLong()).isEqualTo(run.path("id").asLong());

        int dispatcherRunStatus = postStatus("/api/v1/exceptions/" + caseId + "/agent-runs", dispatcher);
        assertThat(dispatcherRunStatus).isEqualTo(403);
        int engineerRunStatus = postStatus("/api/v1/exceptions/" + caseId + "/agent-runs",
                login("engineer-n01"));
        assertThat(engineerRunStatus).isEqualTo(403);

        JsonNode acknowledged = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/exceptions/" + caseId + "/acknowledge", manager, null));
        assertThat(acknowledged.path("status").asText()).isEqualTo("ACKNOWLEDGED");
        assertThat(acknowledged.path("acknowledgedBy").asText()).isEqualTo("manager01");

        JsonNode closed = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/exceptions/" + caseId + "/close", manager,
                Map.of("conclusion", "已确认扩大区域并联系客户改约", "closeReason", "人工协同关闭")));
        assertThat(closed.path("status").asText()).isEqualTo("CLOSED");
        assertThat(closed.path("humanConclusion").asText()).contains("扩大区域");
        assertThat(closed.path("closedBy").asText()).isEqualTo("manager01");

        int closeAgainStatus = postStatus("/api/v1/exceptions/" + caseId + "/close", manager,
                Map.of("conclusion", "重复关闭"));
        assertThat(closeAgainStatus).isEqualTo(409);
        int runClosedStatus = postStatus("/api/v1/exceptions/" + caseId + "/agent-runs", manager);
        assertThat(runClosedStatus).isEqualTo(409);

        JsonNode workOrder = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId, cs));
        assertThat(workOrder.path("status").asText()).isEqualTo("PENDING_ASSIGNMENT");
    }

    @Test
    void partShortageAgentFindsCompatibleStockAndRespectsScope() throws Exception {
        String cs = login("cs01");
        long workOrderId = createWorkOrder(cs, 2002L, 4003L, "P2", "PRINT_QUALITY");

        String dispatcher = login("dispatcher-east");
        JsonNode dispatch = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/dispatch", dispatcher,
                Map.of("mode", "MANUAL", "engineerId", 5003L)));
        assertThat(dispatch.path("dispatched").asBoolean()).isTrue();

        String engineer = login("engineer-e03");
        json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/accept", engineer, null));
        json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/diagnosis", engineer,
                Map.of("diagnosisNote", "定影组件异常，需更换进纸辊")));

        ResponseEntity<String> reserveResponse = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/part-reservations",
                engineer, Map.of(
                        "requestNo", "P7-SHORT-" + UUID.randomUUID(),
                        "sparePartId", 6003L,
                        "warehouseCode", "WH-EAST",
                        "quantity", 1,
                        "reason", "P7 缺货异常验证"));
        assertThat(reserveResponse.getStatusCode().value()).isEqualTo(409);

        JsonNode exceptionCase = findCase(workOrderId, "PART_SHORTAGE", cs);
        long caseId = exceptionCase.path("id").asLong();
        JsonNode caseDetail = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/exceptions/" + caseId, cs));
        assertThat(caseDetail.path("context").path("sparePartId").asLong()).isEqualTo(6003L);

        String manager = login("manager01");
        JsonNode run = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/exceptions/" + caseId + "/agent-runs", manager, null));
        assertThat(run.path("status").asText()).isIn("COMPLETED", "DEGRADED");
        assertThat(run.path("steps").findValuesAsText("toolName")).contains("SPARE_INVENTORY");
        assertThat(run.path("recommendation").asText()).contains("PART-DEMO-001");
        assertThat(run.path("recommendedActions").toString()).contains("调拨");

        int otherEngineerStatus = getStatus("/api/v1/exceptions/" + caseId, login("engineer-e01"));
        assertThat(otherEngineerStatus).isEqualTo(404);

        JsonNode workOrder = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId, engineer));
        assertThat(workOrder.path("status").asText()).isEqualTo("DIAGNOSING");
    }

    private JsonNode findCase(long workOrderId, String type, String token) throws Exception {
        JsonNode page = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/exceptions?workOrderId=" + workOrderId + "&exceptionType=" + type, token));
        assertThat(page.path("items")).isNotEmpty();
        return page.path("items").get(0);
    }

    private String login(String username) throws Exception {
        return TestAuthHelper.login(restTemplate, objectMapper, username, devPassword());
    }

    private long createWorkOrder(String token, Long customerId, Long productId,
                                 String priority, String faultCategory) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customerId);
        body.put("customerProductId", productId);
        body.put("rawDescription", "P7 异常协同演示：" + UUID.randomUUID());
        body.put("reportedFault", "设备故障");
        body.put("source", "PHONE");
        body.put("prioritySuggested", priority);
        body.put("faultCategory", faultCategory);
        ResponseEntity<String> request = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests", token, body);
        assertThat(request.getStatusCode().value()).isEqualTo(200);
        long requestId = json(request).path("id").asLong();
        ResponseEntity<String> workOrder = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", token,
                Map.of("priorityConfirmed", priority, "faultCategory", faultCategory));
        assertThat(workOrder.getStatusCode().value()).isEqualTo(200);
        return json(workOrder).path("id").asLong();
    }

    private int postStatus(String path, String token) throws Exception {
        return postStatus(path, token, null);
    }

    private int postStatus(String path, String token, Object body) throws Exception {
        try {
            return TestHttp.post(restTemplate, objectMapper, path, token, body).getStatusCode().value();
        } catch (org.springframework.web.client.HttpStatusCodeException ex) {
            return ex.getStatusCode().value();
        }
    }

    private int getStatus(String path, String token) throws Exception {
        try {
            return TestHttp.get(restTemplate, objectMapper, path, token).getStatusCode().value();
        } catch (org.springframework.web.client.HttpStatusCodeException ex) {
            return ex.getStatusCode().value();
        }
    }

    private JsonNode json(ResponseEntity<String> response) throws Exception {
        assertThat(response.getBody()).isNotBlank();
        assertThat(response.getStatusCode().value()).isIn(200, 201);
        return objectMapper.readTree(response.getBody());
    }
}