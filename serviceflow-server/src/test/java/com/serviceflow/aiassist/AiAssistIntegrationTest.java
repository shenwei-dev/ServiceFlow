package com.serviceflow.aiassist;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.support.AbstractIntegrationTest;
import com.serviceflow.support.TestAuthHelper;
import com.serviceflow.support.TestHttp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AiAssistIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String cs;
    private String manager;
    private String engineer;

    @BeforeEach
    void setUp() throws Exception {
        cs = login("cs01");
        manager = login("manager01");
        engineer = login("engineer-e01");
    }

    @Test
    void triageTextIsExplainableAndAdvisory() throws Exception {
        JsonNode triage = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/ai/triage", cs, Map.of(
                        "rawDescription", "打印机冒烟有焦味，无法开机，现场已断电",
                        "reportedFault", "无法开机")));

        assertThat(triage.path("source").asText()).isEqualTo("RULE");
        assertThat(triage.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(triage.path("aiEnabled").asBoolean()).isFalse();
        assertThat(triage.path("suggestedFaultCategory").asText()).isEqualTo("POWER_FAILURE");
        assertThat(triage.path("suggestedPriority").asText()).isEqualTo("P1");
        assertThat(triage.path("riskFlags").toString()).contains("SAFETY");
        assertThat(triage.path("missingFields").toString()).contains("errorCode", "productModel");
        assertThat(triage.path("requiresHumanConfirmation").asBoolean()).isTrue();
        assertThat(triage.path("analysisNo").asText()).matches("^AI\\d+.*");

        JsonNode jam = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/ai/triage", cs, Map.of(
                        "rawDescription", "设备频繁卡纸，进纸时纸张停住",
                        "reportedFault", "卡纸")));
        assertThat(jam.path("suggestedFaultCategory").asText()).isEqualTo("PAPER_JAM");
        assertThat(jam.path("suggestedPriority").asText()).isEqualTo("P2");

        assertThat(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/ai/triage", engineer, Map.of("rawDescription", "卡纸"))
                .getStatusCode().value()).isEqualTo(403);
        assertThat(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/ai/triage", null, Map.of("rawDescription", "卡纸"))
                .getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void existingRequestTriageUsesRequestContextAndAudits() throws Exception {
        long requestId = createRequest(cs, "打印机打印出现纵向黑带，影响交付", "打印黑带");
        JsonNode triage = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/ai/service-requests/" + requestId + "/triage", cs, null));

        assertThat(triage.path("serviceRequestId").asLong()).isEqualTo(requestId);
        assertThat(triage.path("suggestedFaultCategory").asText()).isEqualTo("PRINT_QUALITY");
        assertThat(triage.path("requiresHumanConfirmation").asBoolean()).isTrue();

        Integer auditRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_ai_analysis", Integer.class);
        assertThat(auditRows).isGreaterThan(0);
        JsonNode analyses = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/ai/analyses?serviceRequestId=" + requestId, manager));
        assertThat(analyses.path("items")).isNotEmpty();
        assertThat(analyses.path("items").get(0).path("analysisType").asText())
                .isEqualTo("SERVICE_REQUEST_TRIAGE");
    }

    @Test
    void summaryAndCustomerReplyAreAdvisoryAndRespectWorkOrderScope() throws Exception {
        long requestId = createRequest(cs, "打印机打印出现纵向黑带，影响交付", "打印黑带");
        JsonNode workOrder = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", cs,
                Map.of("priorityConfirmed", "P2", "faultCategory", "PRINT_QUALITY")));
        long workOrderId = workOrder.path("id").asLong();
        String workOrderNo = workOrder.path("workOrderNo").asText();

        JsonNode summary = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/ai/work-orders/" + workOrderId + "/summary", cs, null));
        assertThat(summary.path("workOrderId").asLong()).isEqualTo(workOrderId);
        assertThat(summary.path("source").asText()).isEqualTo("RULE");
        assertThat(summary.path("aiEnabled").asBoolean()).isFalse();
        assertThat(summary.path("summary").asText()).contains(workOrderNo, "PENDING_ASSIGNMENT");
        assertThat(summary.path("pendingActions")).isNotEmpty();

        JsonNode reply = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/ai/work-orders/" + workOrderId + "/customer-reply", cs, null));
        assertThat(reply.path("reply").asText()).contains(workOrderNo);
        assertThat(reply.path("requiresHumanConfirmation").asBoolean()).isTrue();
        assertThat(reply.path("source").asText()).isEqualTo("RULE");

        JsonNode current = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId, cs));
        assertThat(current.path("status").asText()).isEqualTo("PENDING_ASSIGNMENT");

        assertThat(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/ai/work-orders/" + workOrderId + "/summary", engineer, null)
                .getStatusCode().value()).isEqualTo(404);

        JsonNode analyses = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/ai/analyses?workOrderId=" + workOrderId, manager));
        assertThat(analyses.path("items").findValuesAsText("analysisNo"))
                .contains(summary.path("analysisNo").asText(), reply.path("analysisNo").asText());
        assertThat(analyses.path("items").findValuesAsText("analysisType"))
                .contains("WORK_ORDER_SUMMARY", "CUSTOMER_REPLY");
    }

    @Test
    void blankTriageInputIsRejected() throws Exception {
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/ai/triage", cs, Map.of("rawDescription", " "));
        assertThat(response.getStatusCode().value()).isEqualTo(400);
    }

    private long createRequest(String token, String rawDescription, String reportedFault)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", 2001L);
        body.put("customerProductId", 4001L);
        body.put("rawDescription", rawDescription);
        body.put("reportedFault", reportedFault);
        body.put("source", "PHONE");
        body.put("prioritySuggested", "P2");
        body.put("faultCategory", "PRINT_QUALITY");
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests", token, body);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return json(response).path("id").asLong();
    }

    private String login(String username) throws Exception {
        return TestAuthHelper.login(restTemplate, objectMapper, username, devPassword());
    }

    private JsonNode json(ResponseEntity<String> response) throws Exception {
        assertThat(response.getBody()).isNotBlank();
        return objectMapper.readTree(response.getBody());
    }
}