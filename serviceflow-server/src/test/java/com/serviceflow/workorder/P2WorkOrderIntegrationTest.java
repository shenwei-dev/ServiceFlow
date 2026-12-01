package com.serviceflow.workorder;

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

import java.util.ArrayList;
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
class P2WorkOrderIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void manualRequestCreatesWorkOrderWithHistoryAuditAndTimeline() throws Exception {
        String token = login("cs01");
        long requestId = createRequest(token, requestBody(2001L, 4001L, "P2", "PRINT_QUALITY"));
        JsonNode request = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId, token));
        assertThat(request.path("requestNo").asText()).matches("^SR\\d{8}\\d{6}$");
        assertThat(request.path("status").asText()).isEqualTo("SUBMITTED");
        assertThat(request.path("contactPhone").asText()).isEqualTo("138****0001");

        JsonNode workOrder = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", token,
                confirmBody("P2", null)));
        long workOrderId = workOrder.path("id").asLong();

        assertThat(workOrder.path("workOrderNo").asText()).matches("^WO\\d{8}\\d{6}$");
        assertThat(workOrder.path("status").asText()).isEqualTo("PENDING_ASSIGNMENT");
        assertThat(workOrder.path("version").asInt()).isEqualTo(1);
        assertThat(workOrder.path("warrantyStatus").asText()).isIn(
                "IN_WARRANTY", "OUT_OF_WARRANTY");
        assertThat(workOrder.path("warrantyBasis").asText()).isNotBlank();
        assertThat(workOrder.path("contactPhone").asText()).isEqualTo("138****0001");
        assertThat(workOrder.path("customerSnapshot").path("name").asText())
                .isEqualTo("演示客户-华东制造");
        assertThat(workOrder.path("productSnapshot").path("serialNo").asText())
                .isEqualTo("SN-DEMO-0001");
        assertThat(workOrder.path("submittedAt").asText()).endsWith("Z");

        JsonNode detail = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId, token));
        assertThat(detail.path("status").asText()).isEqualTo("PENDING_ASSIGNMENT");

        JsonNode timeline = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/timeline?page=1&size=20", token));
        assertThat(timeline.path("total").asLong()).isGreaterThanOrEqualTo(3);
        List<String> types = new ArrayList<>();
        for (JsonNode item : timeline.path("items")) {
            types.add(item.path("type").asText());
        }
        assertThat(types).contains("SERVICE_REQUEST_SUBMITTED", "STATUS_CREATE", "STATUS_CONFIRM");
        assertThat(timeline.path("items").get(2).path("traceId").asText()).isNotBlank();

        Integer workOrderCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_work_order WHERE service_request_id = ?",
                Integer.class, requestId);
        Integer historyCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_work_order_status_history WHERE work_order_id = ?",
                Integer.class, workOrderId);
        Integer auditCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_audit_log WHERE resource = 'WORK_ORDER' " +
                        "AND resource_id = ? AND result = 'SUCCESS'", Integer.class,
                String.valueOf(workOrderId));
        assertThat(workOrderCount).isEqualTo(1);
        assertThat(historyCount).isEqualTo(2);
        assertThat(auditCount).isEqualTo(2);
    }

    @Test
    void repeatedConfirmIsIdempotent() throws Exception {
        String token = login("cs01");
        long requestId = createRequest(token, requestBody(2001L, 4002L, "P3", "PAPER_JAM"));
        JsonNode first = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", token,
                confirmBody("P3", null)));
        JsonNode second = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", token,
                confirmBody("P2", "PRINT_QUALITY")));

        assertThat(second.path("id").asLong()).isEqualTo(first.path("id").asLong());
        assertThat(second.path("workOrderNo").asText()).isEqualTo(first.path("workOrderNo").asText());
        assertThat(second.path("priority").asText()).isEqualTo("P3");
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_work_order WHERE service_request_id = ?",
                Integer.class, requestId);
        Integer history = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_work_order_status_history WHERE work_order_id = ?",
                Integer.class, first.path("id").asLong());
        assertThat(count).isEqualTo(1);
        assertThat(history).isEqualTo(2);
    }

    @Test
    void draftRequestNeedsHumanConfirmationBeforeConversion() throws Exception {
        String token = login("cs01");
        long requestId = createRequest(token, requestBody(2001L, 4001L, null, null));
        JsonNode draft = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId, token));
        assertThat(draft.path("status").asText()).isEqualTo("DRAFT");

        ResponseEntity<String> incomplete = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", token,
                confirmBody("P2", null));
        assertThat(incomplete.getStatusCode().value()).isEqualTo(400);
        assertThat(json(incomplete).path("code").asText()).isEqualTo("SF_SR_400_001");

        ResponseEntity<String> confirmed = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", token,
                confirmBody("P2", "PRINT_QUALITY"));
        assertThat(confirmed.getStatusCode().value()).isEqualTo(200);
        JsonNode workOrder = json(confirmed);
        assertThat(workOrder.path("faultCategory").asText()).isEqualTo("PRINT_QUALITY");
        assertThat(workOrder.path("priority").asText()).isEqualTo("P2");
    }

    @Test
    void illegalTransitionAndMissingCancelReasonAreRejected() throws Exception {
        String token = login("admin");
        long requestId = createRequest(token, requestBody(2001L, 4001L, "P2", "PRINT_QUALITY"));
        long workOrderId = confirm(token, requestId, confirmBody("P2", null));

        jdbcTemplate.update("UPDATE sf_work_order SET status = 'REPAIRING' WHERE id = ?", workOrderId);
        ResponseEntity<String> illegal = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/cancel", token,
                Map.of("reason", "客户取消"));
        assertThat(illegal.getStatusCode().value()).isEqualTo(409);
        assertThat(json(illegal).path("code").asText()).isEqualTo("SF_WO_409_001");

        long otherId = confirm(token,
                createRequest(token, requestBody(2002L, 4003L, "P2", "PRINT_QUALITY")),
                confirmBody("P2", null));
        ResponseEntity<String> noReason = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + otherId + "/cancel", token, Map.of("reason", ""));
        assertThat(noReason.getStatusCode().value()).isEqualTo(400);
        assertThat(json(noReason).path("details").get(0).path("field").asText()).isEqualTo("reason");
    }

    @Test
    void cancelRecordsReasonIsIdempotentAndAudited() throws Exception {
        String token = login("admin");
        long requestId = createRequest(token, requestBody(2001L, 4002L, "P2", "POWER_FAILURE"));
        long workOrderId = confirm(token, requestId, confirmBody("P2", null));

        JsonNode cancelled = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/cancel", token,
                Map.of("reason", "客户撤回报修")));
        assertThat(cancelled.path("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.path("cancelReason").asText()).isEqualTo("客户撤回报修");
        assertThat(cancelled.path("cancelledAt").asText()).endsWith("Z");
        assertThat(cancelled.path("version").asInt()).isEqualTo(2);

        JsonNode repeated = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/cancel", token,
                Map.of("reason", "再次取消")));
        assertThat(repeated.path("status").asText()).isEqualTo("CANCELLED");
        assertThat(repeated.path("version").asInt()).isEqualTo(2);

        Integer history = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_work_order_status_history WHERE work_order_id = ?",
                Integer.class, workOrderId);
        Integer cancelAudit = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_audit_log WHERE action = 'WORK_ORDER_CANCEL' " +
                        "AND resource_id = ?", Integer.class, String.valueOf(workOrderId));
        assertThat(history).isEqualTo(3);
        assertThat(cancelAudit).isEqualTo(1);

        JsonNode timeline = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/timeline?page=1&size=20", token));
        List<String> types = new ArrayList<>();
        for (JsonNode item : timeline.path("items")) {
            types.add(item.path("type").asText());
        }
        assertThat(types).contains("STATUS_CANCEL");
    }

    @Test
    void concurrentConfirmCreatesOnlyOneWorkOrder() throws Exception {
        String token = login("cs01");
        long requestId = createRequest(token, requestBody(2001L, 4001L, "P2", "PRINT_QUALITY"));
        Map<String, Object> body = confirmBody("P2", null);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<ResponseEntity<String>> task = () -> {
                start.await();
                return TestHttp.post(restTemplate, objectMapper,
                        "/api/v1/service-requests/" + requestId + "/confirm", token, body);
            };
            Future<ResponseEntity<String>> first = executor.submit(task);
            Future<ResponseEntity<String>> second = executor.submit(task);
            start.countDown();
            ResponseEntity<String> firstResponse = first.get(20, TimeUnit.SECONDS);
            ResponseEntity<String> secondResponse = second.get(20, TimeUnit.SECONDS);

            assertThat(firstResponse.getStatusCode().value()).isEqualTo(200);
            assertThat(secondResponse.getStatusCode().value()).isEqualTo(200);
            assertThat(json(firstResponse).path("id").asLong())
                    .isEqualTo(json(secondResponse).path("id").asLong());
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM sf_work_order WHERE service_request_id = ?",
                    Integer.class, requestId);
            assertThat(count).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void permissionsAndDataScopesAreEnforced() throws Exception {
        String admin = login("admin");
        long eastRequest = createRequest(admin, requestBody(2001L, 4001L, "P2", "PRINT_QUALITY"));
        long eastWorkOrder = confirm(admin, eastRequest, confirmBody("P2", null));
        long northRequest = createRequest(admin, requestBody(2003L, 4006L, "P2", "PRINT_QUALITY"));
        long northWorkOrder = confirm(admin, northRequest, confirmBody("P2", null));

        assertThat(TestHttp.post(restTemplate, objectMapper, "/api/v1/service-requests", null,
                requestBody(2001L, 4001L, "P2", "PRINT_QUALITY"))
                .getStatusCode().value()).isEqualTo(401);
        assertThat(TestHttp.post(restTemplate, objectMapper, "/api/v1/service-requests",
                login("warehouse01"), requestBody(2001L, 4001L, "P2", "PRINT_QUALITY"))
                .getStatusCode().value()).isEqualTo(403);

        JsonNode engineerList = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders?page=1&size=20", login("engineer-e01")));
        for (JsonNode item : engineerList.path("items")) {
            assertThat(item.path("currentEngineerId").asLong()).isEqualTo(5001L);
        }
        assertThat(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + eastWorkOrder + "/cancel", login("engineer-e01"),
                Map.of("reason", "越权取消")).getStatusCode().value()).isEqualTo(403);

        JsonNode dispatcherList = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders?page=1&size=50", login("dispatcher-east")));
        assertThat(dispatcherList.path("total").asLong()).isGreaterThanOrEqualTo(1);
        for (JsonNode item : dispatcherList.path("items")) {
            assertThat(item.path("regionCode").asText()).isEqualTo("CN-EAST");
        }
        assertThat(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + northWorkOrder, login("dispatcher-east"))
                .getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void warrantyIsUnknownWhenPurchaseInformationIsMissing() throws Exception {
        String token = login("cs01");
        String serial = unique("SN-P2-");
        ResponseEntity<String> productResponse = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/customers/2001/products", token,
                Map.of("productModelId", 3001, "serialNo", serial, "status", "ACTIVE"));
        assertThat(productResponse.getStatusCode().value()).isEqualTo(200);
        long productId = json(productResponse).path("id").asLong();

        long requestId = createRequest(token, requestBody(2001L, productId, "P2", "PRINT_QUALITY"));
        JsonNode workOrder = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", token,
                confirmBody("P2", null)));
        assertThat(workOrder.path("warrantyStatus").asText()).isEqualTo("UNKNOWN");
        assertThat(workOrder.path("warrantyBasis").asText()).contains("信息不足");
    }

    @Test
    void businessNumbersAreUniqueAndFormatted() throws Exception {
        String token = login("cs01");
        long first = createRequest(token, requestBody(2001L, 4001L, "P2", "PRINT_QUALITY"));
        long second = createRequest(token, requestBody(2001L, 4002L, "P2", "PAPER_JAM"));
        String firstNo = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/service-requests/" + first, token)).path("requestNo").asText();
        String secondNo = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/service-requests/" + second, token)).path("requestNo").asText();
        assertThat(firstNo).isNotEqualTo(secondNo).matches("^SR\\d{8}\\d{6}$");
        assertThat(secondNo).matches("^SR\\d{8}\\d{6}$");

        String firstWo = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + first + "/confirm", token,
                confirmBody("P2", null))).path("workOrderNo").asText();
        String secondWo = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + second + "/confirm", token,
                confirmBody("P2", null))).path("workOrderNo").asText();
        assertThat(firstWo).isNotEqualTo(secondWo).matches("^WO\\d{8}\\d{6}$");
        Integer sequenceRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_business_number", Integer.class);
        assertThat(sequenceRows).isGreaterThanOrEqualTo(4);
    }

    @Test
    void validationAndPaginationFailurePaths() throws Exception {
        String token = login("cs01");
        Map<String, Object> badSource = requestBody(2001L, 4001L, "P2", "PRINT_QUALITY");
        badSource.put("source", "BOGUS");
        ResponseEntity<String> invalidSource = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests", token, badSource);
        assertThat(invalidSource.getStatusCode().value()).isEqualTo(400);
        assertThat(json(invalidSource).path("details").get(0).path("field").asText())
                .isEqualTo("source");

        long requestId = createRequest(token, requestBody(2001L, 4001L, "P2", "PRINT_QUALITY"));
        ResponseEntity<String> badPriority = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", token,
                confirmBody("P9", null));
        assertThat(badPriority.getStatusCode().value()).isEqualTo(400);
        assertThat(json(badPriority).path("details").get(0).path("field").asText())
                .isEqualTo("priorityConfirmed");

        assertThat(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders?page=1&size=101", token).getStatusCode().value())
                .isEqualTo(400);
        assertThat(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/999999", token).getStatusCode().value())
                .isEqualTo(404);
    }

    @Test
    void allVersionedMigrationsAreApplied() {
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_work_order_status_history", Integer.class))
                .isGreaterThanOrEqualTo(0);
        Integer permissions = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_permission", Integer.class);
        assertThat(permissions).isEqualTo(29);
    }

    private String login(String username) throws Exception {
        return TestAuthHelper.login(restTemplate, objectMapper, username, devPassword());
    }

    private long createRequest(String token, Map<String, Object> body) throws Exception {
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests", token, body);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return json(response).path("id").asLong();
    }

    private long confirm(String token, long requestId, Map<String, Object> body) throws Exception {
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", token, body);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return json(response).path("id").asLong();
    }

    private JsonNode json(ResponseEntity<String> response) throws Exception {
        return objectMapper.readTree(response.getBody());
    }

    private static Map<String, Object> requestBody(Long customerId, Long productId,
                                                   String priority, String faultCategory) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customerId);
        body.put("customerProductId", productId);
        body.put("rawDescription", "演示报修：设备无法正常工作，请安排检查");
        body.put("reportedFault", "无法开机");
        body.put("source", "PHONE");
        if (priority != null) {
            body.put("prioritySuggested", priority);
        }
        if (faultCategory != null) {
            body.put("faultCategory", faultCategory);
        }
        return body;
    }

    private static Map<String, Object> confirmBody(String priority, String faultCategory) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("priorityConfirmed", priority);
        if (faultCategory != null) {
            body.put("faultCategory", faultCategory);
        }
        return body;
    }

    private static String unique(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 8);
    }
}
