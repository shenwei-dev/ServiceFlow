package com.serviceflow.dispatch;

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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class P3DispatchIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void candidatesAreFilteredAndScoredWithReasons() throws Exception {
        String cs = login("cs01");
        long workOrderId = createWorkOrder(cs, 2001L, 4001L, "P2", "PRINT_QUALITY");
        String dispatcher = login("dispatcher-east");

        ResponseEntity<String> response = TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/engineer-candidates", dispatcher);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode candidates = objectMapper.readTree(response.getBody());
        assertThat(candidates.size()).isGreaterThan(0);
        int previousScore = Integer.MAX_VALUE;
        for (JsonNode candidate : candidates) {
            assertThat(candidate.path("regionCode").asText()).isEqualTo("CN-EAST");
            assertThat(candidate.path("score").asInt()).isGreaterThan(0);
            assertThat(candidate.path("reasons").size()).isGreaterThan(0);
            assertThat(candidate.path("score").asInt()).isLessThanOrEqualTo(previousScore);
            previousScore = candidate.path("score").asInt();
            assertThat(candidate.path("engineerId").asLong()).isNotEqualTo(5002L);
            assertThat(candidate.path("engineerId").asLong()).isNotEqualTo(5004L);
        }
    }

    @Test
    void manualDispatchAcceptRejectAndReassignKeepSingleOwner() throws Exception {
        String cs = login("cs01");
        String dispatcher = login("dispatcher-east");
        long workOrderId = createWorkOrder(cs, 2001L, 4001L, "P2", "PRINT_QUALITY");
        int loadBefore = loadOf(5003L);

        JsonNode dispatched = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/dispatch", dispatcher,
                Map.of("mode", "MANUAL", "engineerId", 5003)));
        assertThat(dispatched.path("dispatched").asBoolean()).isTrue();
        assertThat(dispatched.path("workOrderStatus").asText()).isEqualTo("ASSIGNED");
        assertThat(dispatched.path("assignmentId").asLong()).isPositive();
        assertThat(loadOf(5003L)).isEqualTo(loadBefore + 1);

        JsonNode accepted = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/accept", login("engineer-e03"), null));
        assertThat(accepted.path("workOrderStatus").asText()).isEqualTo("ACCEPTED");
        JsonNode sla = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla", dispatcher));
        assertThat(sla.path("firstRespondedAt").asText()).isNotBlank();
        assertThat(sla.path("responseStatus").asText()).isEqualTo("MET");

        JsonNode reassigned = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/reassign", dispatcher,
                Map.of("engineerId", 5001, "reason", "工程师负载调整")));
        assertThat(reassigned.path("workOrderStatus").asText()).isEqualTo("ASSIGNED");
        assertThat(loadOf(5003L)).isEqualTo(loadBefore);
        Integer activeAssignments = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_assignment WHERE work_order_id = ? " +
                        "AND status IN ('ASSIGNED','ACCEPTED')", Integer.class, workOrderId);
        assertThat(activeAssignments).isEqualTo(1);

        JsonNode rejected = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/reject-assignment",
                login("engineer-e01"), Map.of("reason", "无法按时到场")));
        assertThat(rejected.path("workOrderStatus").asText()).isEqualTo("PENDING_ASSIGNMENT");
        Integer currentEngineer = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_work_order WHERE id = ? AND current_engineer_id IS NOT NULL",
                Integer.class, workOrderId);
        assertThat(currentEngineer).isZero();
    }

    @Test
    void repeatedDispatchIsIdempotentAndEligibilityIsEnforced() throws Exception {
        String cs = login("cs01");
        String dispatcher = login("dispatcher-east");
        long workOrderId = createWorkOrder(cs, 2001L, 4002L, "P3", "PAPER_JAM");
        int loadBefore = loadOf(5003L);

        JsonNode first = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/dispatch", dispatcher,
                Map.of("mode", "MANUAL", "engineerId", 5003)));
        JsonNode second = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/dispatch", dispatcher,
                Map.of("mode", "MANUAL", "engineerId", 5003)));
        assertThat(second.path("assignmentId").asLong()).isEqualTo(first.path("assignmentId").asLong());
        assertThat(loadOf(5003L)).isEqualTo(loadBefore + 1);

        long another = createWorkOrder(cs, 2002L, 4003L, "P2", "PRINT_QUALITY");
        ResponseEntity<String> wrongRegion = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + another + "/dispatch", dispatcher,
                Map.of("mode", "MANUAL", "engineerId", 5004));
        assertThat(wrongRegion.getStatusCode().value()).isEqualTo(409);
        assertThat(json(wrongRegion).path("code").asText()).isEqualTo("SF_DISPATCH_409_001");

        ResponseEntity<String> overloaded = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + another + "/dispatch", dispatcher,
                Map.of("mode", "MANUAL", "engineerId", 5002));
        assertThat(overloaded.getStatusCode().value()).isEqualTo(409);
    }

    @Test
    void concurrentDispatchCreatesOnlyOneAssignment() throws Exception {
        String cs = login("cs01");
        String dispatcher = login("dispatcher-east");
        long workOrderId = createWorkOrder(cs, 2001L, 4001L, "P2", "PRINT_QUALITY");
        int load5001 = loadOf(5001L);
        int load5003 = loadOf(5003L);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<ResponseEntity<String>> firstTask = () -> {
                start.await();
                return TestHttp.post(restTemplate, objectMapper,
                        "/api/v1/work-orders/" + workOrderId + "/dispatch", dispatcher,
                        Map.of("mode", "MANUAL", "engineerId", 5001));
            };
            Callable<ResponseEntity<String>> secondTask = () -> {
                start.await();
                return TestHttp.post(restTemplate, objectMapper,
                        "/api/v1/work-orders/" + workOrderId + "/dispatch", dispatcher,
                        Map.of("mode", "MANUAL", "engineerId", 5003));
            };
            Future<ResponseEntity<String>> first = executor.submit(firstTask);
            Future<ResponseEntity<String>> second = executor.submit(secondTask);
            start.countDown();
            int firstStatus = first.get(20, TimeUnit.SECONDS).getStatusCode().value();
            int secondStatus = second.get(20, TimeUnit.SECONDS).getStatusCode().value();

            assertThat(List.of(firstStatus, secondStatus)).containsExactlyInAnyOrder(200, 409);
            Integer assignments = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM sf_assignment WHERE work_order_id = ?",
                    Integer.class, workOrderId);
            assertThat(assignments).isEqualTo(1);
            assertThat(loadOf(5001L) + loadOf(5003L)).isEqualTo(load5001 + load5003 + 1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void noCandidateCreatesExplicitExceptionCase() throws Exception {
        String cs = login("cs01");
        String dispatcher = login("dispatcher-north");
        long workOrderId = createWorkOrder(cs, 2004L, 4008L, "P2", "OTHER");

        JsonNode candidates = objectMapper.readTree(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/engineer-candidates", dispatcher).getBody());
        assertThat(candidates.size()).isZero();

        JsonNode result = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/dispatch", dispatcher,
                Map.of("mode", "AUTO")));
        assertThat(result.path("dispatched").asBoolean()).isFalse();
        assertThat(result.path("exceptionNo").asText()).startsWith("EXC");
        assertThat(result.path("exceptionType").asText()).isEqualTo("NO_AVAILABLE_ENGINEER");

        JsonNode exceptions = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/exceptions?workOrderId=" + workOrderId, login("admin")));
        assertThat(exceptions.path("total").asLong()).isEqualTo(1);
        assertThat(exceptions.path("items").get(0).path("triggerReason").asText())
                .contains("无满足技能");
    }

    @Test
    void permissionsAndDataScopesAreEnforced() throws Exception {
        String cs = login("cs01");
        String dispatcherEast = login("dispatcher-east");
        long workOrderId = createWorkOrder(cs, 2001L, 4001L, "P2", "PRINT_QUALITY");

        assertThat(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/engineer-candidates", null)
                .getStatusCode().value()).isEqualTo(401);
        assertThat(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/engineer-candidates", login("engineer-e01"))
                .getStatusCode().value()).isEqualTo(403);
        assertThat(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/dispatch", cs,
                Map.of("mode", "AUTO")).getStatusCode().value()).isEqualTo(403);
        assertThat(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/dispatch", login("dispatcher-north"),
                Map.of("mode", "AUTO")).getStatusCode().value()).isEqualTo(404);

        JsonNode dispatched = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/dispatch", dispatcherEast,
                Map.of("mode", "MANUAL", "engineerId", 5003)));
        assertThat(dispatched.path("dispatched").asBoolean()).isTrue();
        assertThat(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/accept", login("engineer-e01"), null)
                .getStatusCode().value()).isEqualTo(404);
        assertThat(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/accept", login("warehouse01"), null)
                .getStatusCode().value()).isEqualTo(403);
    }

    private String login(String username) throws Exception {
        return TestAuthHelper.login(restTemplate, objectMapper, username, devPassword());
    }

    private long createWorkOrder(String token, Long customerId, Long productId,
                                 String priority, String faultCategory) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customerId);
        body.put("customerProductId", productId);
        body.put("rawDescription", "P3 演示报修：" + UUID.randomUUID());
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
                Map.of("priorityConfirmed", priority));
        assertThat(workOrder.getStatusCode().value()).isEqualTo(200);
        return json(workOrder).path("id").asLong();
    }

    private int loadOf(Long engineerId) {
        Integer load = jdbcTemplate.queryForObject(
                "SELECT active_order_count FROM sf_engineer WHERE id = ?", Integer.class, engineerId);
        assertThat(load).isNotNull();
        return load;
    }

    private JsonNode json(ResponseEntity<String> response) throws Exception {
        return objectMapper.readTree(response.getBody());
    }
}
