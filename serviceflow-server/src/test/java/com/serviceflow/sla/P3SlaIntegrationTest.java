package com.serviceflow.sla;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class P3SlaIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void slaInstanceIsCreatedFromConfiguredPolicy() throws Exception {
        String cs = login("cs01");
        long workOrderId = createWorkOrder(cs, "P2", "PRINT_QUALITY");
        JsonNode detail = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId, cs));
        Instant submittedAt = Instant.parse(detail.path("submittedAt").asText());

        JsonNode sla = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla", cs));
        assertThat(sla.path("priority").asText()).isEqualTo("P2");
        assertThat(Duration.between(submittedAt,
                Instant.parse(sla.path("responseDueAt").asText())).toMinutes()).isEqualTo(120);
        assertThat(Duration.between(submittedAt,
                Instant.parse(sla.path("resolutionDueAt").asText())).toMinutes()).isEqualTo(1440);
        assertThat(sla.path("responseStatus").asText()).isEqualTo("ON_TIME");
        assertThat(sla.path("resolutionStatus").asText()).isEqualTo("ON_TIME");

        JsonNode events = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla/events?page=1&size=20", cs));
        assertThat(events.path("items").get(0).path("eventType").asText()).isEqualTo("START");
    }

    @Test
    void acceptRecordsFirstResponse() throws Exception {
        String cs = login("cs01");
        String dispatcher = login("dispatcher-east");
        long workOrderId = createWorkOrder(cs, "P2", "PRINT_QUALITY");
        TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/dispatch", dispatcher,
                Map.of("mode", "MANUAL", "engineerId", 5003));
        TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/accept", login("engineer-e03"), null);

        JsonNode sla = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla", dispatcher));
        assertThat(sla.path("firstRespondedAt").asText()).isNotBlank();
        assertThat(sla.path("responseStatus").asText()).isEqualTo("MET");
        JsonNode events = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla/events?page=1&size=20", dispatcher));
        boolean hasResponse = false;
        for (JsonNode item : events.path("items")) {
            if ("RESPONSE".equals(item.path("eventType").asText())) {
                hasResponse = true;
            }
        }
        assertThat(hasResponse).isTrue();
    }

    @Test
    void pauseResumeOnlyExtendsResolutionDueAndRecordsEvents() throws Exception {
        String cs = login("cs01");
        String manager = login("dispatcher-east");
        long workOrderId = createWorkOrder(cs, "P2", "PRINT_QUALITY");
        JsonNode before = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla", manager));
        String responseDueBefore = before.path("responseDueAt").asText();
        String resolutionDueBefore = before.path("resolutionDueAt").asText();

        JsonNode paused = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla/pause", manager,
                Map.of("pauseType", "PARTS", "reason", "等待备件到货")));
        assertThat(paused.path("resolutionStatus").asText()).isEqualTo("PAUSED");
        assertThat(paused.path("responseDueAt").asText()).isEqualTo(responseDueBefore);
        assertThat(paused.path("resolutionDueAt").asText()).isEqualTo(resolutionDueBefore);

        ResponseEntity<String> duplicatePause = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla/pause", manager,
                Map.of("pauseType", "PARTS", "reason", "重复暂停"));
        assertThat(duplicatePause.getStatusCode().value()).isEqualTo(409);
        assertThat(json(duplicatePause).path("code").asText()).isEqualTo("SF_SLA_409_001");

        Thread.sleep(1100);
        JsonNode resumed = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla/resume", manager,
                Map.of("reason", "备件已到货")));
        assertThat(resumed.path("responseDueAt").asText()).isEqualTo(responseDueBefore);
        assertThat(Duration.between(Instant.parse(resolutionDueBefore),
                Instant.parse(resumed.path("resolutionDueAt").asText())).getSeconds())
                .isGreaterThanOrEqualTo(1);
        assertThat(resumed.path("pausedDurationSeconds").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(resumed.path("resolutionStatus").asText()).isIn("ON_TIME", "BREACHED");

        JsonNode events = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla/events?page=1&size=20", manager));
        boolean hasPause = false;
        boolean hasResume = false;
        for (JsonNode item : events.path("items")) {
            hasPause |= "PAUSE".equals(item.path("eventType").asText());
            hasResume |= "RESUME".equals(item.path("eventType").asText());
        }
        assertThat(hasPause).isTrue();
        assertThat(hasResume).isTrue();
    }

    @Test
    void partsPauseIsRejectedWhenPolicyDisallowsIt() throws Exception {
        String cs = login("cs01");
        long workOrderId = createWorkOrder(cs, "P4", "OTHER");
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla/pause", login("dispatcher-east"),
                Map.of("pauseType", "PARTS", "reason", "P4 不允许备件暂停"));
        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(json(response).path("code").asText()).isEqualTo("SF_SLA_409_001");
    }

    @Test
    void repeatedScanIsIdempotentAndEscalationIsBounded() throws Exception {
        String cs = login("cs01");
        String admin = login("admin");
        long workOrderId = createWorkOrder(cs, "P1", "PRINT_QUALITY");
        Timestamp past = Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC).minusHours(2));
        jdbcTemplate.update("UPDATE sf_sla_instance SET response_due_at = ?, resolution_due_at = ? " +
                "WHERE work_order_id = ?", past, past, workOrderId);

        for (int i = 0; i < 4; i++) {
            ResponseEntity<String> scan = TestHttp.post(restTemplate, objectMapper,
                    "/api/v1/sla/scan", admin, null);
            assertThat(scan.getStatusCode().value()).isEqualTo(200);
        }

        JsonNode sla = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla", admin));
        assertThat(sla.path("responseStatus").asText()).isEqualTo("BREACHED");
        assertThat(sla.path("resolutionStatus").asText()).isEqualTo("BREACHED");
        assertThat(sla.path("lastEscalationLevel").asInt()).isEqualTo(3);

        Integer escalationCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_sla_event WHERE work_order_id = ? AND event_type = 'ESCALATION'",
                Integer.class, workOrderId);
        Integer distinctKeys = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT event_key) FROM sf_sla_event WHERE work_order_id = ? " +
                        "AND event_type = 'ESCALATION'", Integer.class, workOrderId);
        assertThat(escalationCount).isEqualTo(3);
        assertThat(distinctKeys).isEqualTo(3);

        JsonNode events = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla/events?page=1&size=50", admin));
        boolean timeout = false;
        for (JsonNode item : events.path("items")) {
            timeout |= item.path("eventType").asText().contains("TIMEOUT");
        }
        assertThat(timeout).isTrue();
    }

    @Test
    void slaEndpointsRequireAuthenticationAndPermission() throws Exception {
        String cs = login("cs01");
        long workOrderId = createWorkOrder(cs, "P2", "PRINT_QUALITY");
        assertThat(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla", null)
                .getStatusCode().value()).isEqualTo(401);
        assertThat(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla/pause", cs,
                Map.of("pauseType", "PARTS", "reason", "无权限"))
                .getStatusCode().value()).isEqualTo(403);
        assertThat(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/sla/scan", null, null).getStatusCode().value()).isEqualTo(401);
    }

    private String login(String username) throws Exception {
        return TestAuthHelper.login(restTemplate, objectMapper, username, devPassword());
    }

    private long createWorkOrder(String token, String priority, String faultCategory) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", 2001);
        body.put("customerProductId", 4001);
        body.put("rawDescription", "P3 SLA 演示报修：" + UUID.randomUUID());
        body.put("reportedFault", "设备异常");
        body.put("source", "PHONE");
        body.put("prioritySuggested", priority);
        body.put("faultCategory", faultCategory);
        ResponseEntity<String> request = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests", token, body);
        assertThat(request.getStatusCode().value()).isEqualTo(200);
        long requestId = json(request).path("id").asLong();
        ResponseEntity<String> workOrder = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", token,
                Map.of("priorityConfirmed", priority));
        assertThat(workOrder.getStatusCode().value()).isEqualTo(200);
        return json(workOrder).path("id").asLong();
    }

    private JsonNode json(ResponseEntity<String> response) throws Exception {
        return objectMapper.readTree(response.getBody());
    }
}
