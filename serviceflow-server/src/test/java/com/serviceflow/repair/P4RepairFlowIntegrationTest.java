package com.serviceflow.repair;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.support.AbstractIntegrationTest;
import com.serviceflow.support.TestAuthHelper;
import com.serviceflow.support.TestHttp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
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
class P4RepairFlowIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String cs;
    private String dispatcher;
    private String engineer;
    private String manager;
    private String warehouse;

    @BeforeEach
    void setUp() throws Exception {
        
        jdbcTemplate.update("UPDATE sf_engineer SET active_order_count = 0 WHERE id IN (5001, 5003, 5004)");
        cs = login("cs01");
        dispatcher = login("dispatcher-east");
        engineer = login("engineer-e03");
        manager = login("manager01");
        warehouse = login("warehouse01");
    }

    @Test
    void fullNoAiFlowFromDiagnosisToClosed() throws Exception {
        
        dispatcher = login("dispatcher-north");
        engineer = login("engineer-n01");
        long workOrderId = createWorkOrder(2003L, 4005L, "P2", "PRINT_QUALITY");
        dispatchAndAccept(workOrderId, 5004L, "engineer-n01");
        diagnose(workOrderId);

        long reservationId = reserve(workOrderId, 6001L, "WH-EAST", 1);
        JsonNode consumed = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/part-reservations/" + reservationId + "/consume", warehouse,
                Map.of("reason", "维修领用")));
        assertThat(consumed.path("status").asText()).isEqualTo("CONSUMED");
        assertThat(workOrderStatus(workOrderId)).isEqualTo("DIAGNOSING");

        saveRepairRecord(workOrderId);
        ResponseEntity<String> startWithoutQuote = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/start-repair", engineer, null);
        assertThat(startWithoutQuote.getStatusCode().value()).isEqualTo(409);
        assertThat(json(startWithoutQuote).path("code").asText()).isEqualTo("SF_QUOTE_409_001");
        assertThat(workOrderStatus(workOrderId)).isEqualTo("DIAGNOSING");

        JsonNode quote = createQuote(workOrderId, "200.00", "100.00", "0.00", "0.00");
        long quoteId = quote.path("id").asLong();
        assertThat(quote.path("totalAmount").decimalValue()).isEqualByComparingTo("300.00");
        assertThat(quote.path("payableAmount").decimalValue()).isEqualByComparingTo("300.00");

        JsonNode submitted = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/quotes/" + quoteId + "/submit", engineer, null));
        assertThat(submitted.path("status").asText()).isEqualTo("PENDING_APPROVAL");
        assertThat(workOrderStatus(workOrderId)).isEqualTo("PENDING_QUOTE_APPROVAL");

        JsonNode task = taskFor(submitted.path("quoteNo").asText());
        JsonNode decision = decide(task.path("taskId").asText(), "APPROVE", "报价合理");
        assertThat(decision.path("status").asText()).isEqualTo("APPROVED");
        assertThat(decision.path("callbackStatus").asText()).isEqualTo("DONE");
        assertThat(workOrderStatus(workOrderId)).isEqualTo("REPAIRING");

        JsonNode approvedQuote = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/quotes/" + quoteId, dispatcher));
        assertThat(approvedQuote.path("status").asText()).isEqualTo("APPROVED");
        assertThat(approvedQuote.path("effectiveFlag").asBoolean()).isTrue();

        json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/submit-acceptance", engineer, null));
        assertThat(workOrderStatus(workOrderId)).isEqualTo("PENDING_ACCEPTANCE");
        JsonNode accepted = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/acceptances", cs,
                Map.of("result", "APPROVED", "customerNote", "客户验收通过")));
        assertThat(accepted.path("result").asText()).isEqualTo("APPROVED");
        assertThat(workOrderStatus(workOrderId)).isEqualTo("COMPLETED");

        JsonNode sla = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/sla", dispatcher));
        assertThat(sla.path("resolvedAt").asText()).isNotBlank();
        assertThat(sla.path("resolutionStatus").asText()).isEqualTo("MET");

        ResponseEntity<String> closeBeforeSettlement = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/close", manager, null);
        assertThat(closeBeforeSettlement.getStatusCode().value()).isEqualTo(409);
        assertThat(json(closeBeforeSettlement).path("code").asText()).isEqualTo("SF_WO_409_003");

        JsonNode settlement = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/settlement", manager, null));
        assertThat(settlement.path("simulated").asBoolean()).isTrue();
        assertThat(settlement.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(settlement.path("receivedAmount").decimalValue()).isEqualByComparingTo("300.00");
        JsonNode repeatedSettlement = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/settlement", manager, null));
        assertThat(repeatedSettlement.path("settlementNo").asText())
                .isEqualTo(settlement.path("settlementNo").asText());

        JsonNode closed = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/close", manager, null));
        assertThat(closed.path("status").asText()).isEqualTo("CLOSED");
        ResponseEntity<String> repeatedClose = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/close", manager, null);
        assertThat(repeatedClose.getStatusCode().value()).isEqualTo(409);

        assertThat(count("sf_quote", "work_order_id = " + workOrderId)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT effective_flag FROM sf_quote WHERE id = ?", Boolean.class, quoteId)).isTrue();
        assertThat(count("sf_acceptance", "work_order_id = " + workOrderId)).isEqualTo(1);
        assertThat(count("sf_settlement", "work_order_id = " + workOrderId)).isEqualTo(1);
        assertThat(count("sf_inventory_movement",
                "work_order_id = " + workOrderId + " AND movement_type = 'RESERVE'")).isEqualTo(1);
        assertThat(count("sf_inventory_movement",
                "work_order_id = " + workOrderId + " AND movement_type = 'CONSUME'")).isEqualTo(1);
    }

    @Test
    void quoteRejectionCreatesNewVersionAndOnlyLatestIsEffective() throws Exception {
        long workOrderId = createWorkOrder(2001L, 4002L, "P2", "PRINT_QUALITY");
        dispatchAndAccept(workOrderId, 5003L, "engineer-e03");
        diagnose(workOrderId);
        saveRepairRecord(workOrderId);

        JsonNode first = createQuote(workOrderId, "5000.00", "0.00", "0.00", "0.00");
        long firstId = first.path("id").asLong();
        JsonNode firstSubmitted = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/quotes/" + firstId + "/submit", engineer, null));
        assertThat(firstSubmitted.path("version").asInt()).isEqualTo(1);
        JsonNode firstTask = taskFor(firstSubmitted.path("quoteNo").asText());
        decide(firstTask.path("taskId").asText(), "REJECT", "价格过高，请拆分报价");
        assertThat(workOrderStatus(workOrderId)).isEqualTo("DIAGNOSING");

        JsonNode firstAfter = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/quotes/" + firstId, dispatcher));
        assertThat(firstAfter.path("status").asText()).isEqualTo("REJECTED");
        assertThat(firstAfter.path("effectiveFlag").asBoolean()).isFalse();
        ResponseEntity<String> resubmitRejected = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/quotes/" + firstId + "/submit", engineer, null);
        assertThat(resubmitRejected.getStatusCode().value()).isEqualTo(409);
        assertThat(json(resubmitRejected).path("code").asText()).isEqualTo("SF_QUOTE_409_001");

        JsonNode second = createQuote(workOrderId, "300.00", "100.00", "0.00", "0.00");
        long secondId = second.path("id").asLong();
        assertThat(second.path("version").asInt()).isEqualTo(2);
        JsonNode secondSubmitted = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/quotes/" + secondId + "/submit", engineer, null));
        JsonNode secondTask = taskFor(secondSubmitted.path("quoteNo").asText());
        decide(secondTask.path("taskId").asText(), "APPROVE", "新版本合理");
        assertThat(workOrderStatus(workOrderId)).isEqualTo("REPAIRING");

        JsonNode effective = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/quotes/" + secondId, dispatcher));
        assertThat(effective.path("status").asText()).isEqualTo("APPROVED");
        assertThat(effective.path("effectiveFlag").asBoolean()).isTrue();
        Integer effectiveCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_quote WHERE work_order_id = ? AND effective_flag = TRUE",
                Integer.class, workOrderId);
        assertThat(effectiveCount).isEqualTo(1);
    }

    @Test
    void acceptanceRejectionIncrementsReworkAndAllowsResubmit() throws Exception {
        long workOrderId = createWorkOrder(2001L, 4001L, "P2", "PRINT_QUALITY");
        dispatchAndAccept(workOrderId, 5003L, "engineer-e03");
        diagnose(workOrderId);
        saveRepairRecord(workOrderId);
        JsonNode repairing = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/start-repair", engineer, null));
        assertThat(repairing.path("status").asText()).isEqualTo("REPAIRING");

        json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/submit-acceptance", engineer, null));
        JsonNode rejected = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/acceptances", cs,
                Map.of("result", "REJECTED", "rejectReason", "打印仍有条纹")));
        assertThat(rejected.path("attemptNo").asInt()).isEqualTo(1);
        assertThat(workOrderStatus(workOrderId)).isEqualTo("REPAIRING");
        assertThat(reworkCount(workOrderId)).isEqualTo(1);

        json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/submit-acceptance", engineer, null));
        JsonNode approved = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/acceptances", cs,
                Map.of("result", "APPROVED", "customerNote", "复验通过")));
        assertThat(approved.path("attemptNo").asInt()).isEqualTo(2);
        assertThat(workOrderStatus(workOrderId)).isEqualTo("COMPLETED");
        assertThat(reworkCount(workOrderId)).isEqualTo(1);
        assertThat(count("sf_acceptance", "work_order_id = " + workOrderId)).isEqualTo(2);
    }

    @Test
    void concurrentReservationsDoNotOversellStock() throws Exception {
        long workOrderId = createWorkOrder(2001L, 4001L, "P2", "PRINT_QUALITY");
        dispatchAndAccept(workOrderId, 5003L, "engineer-e03");
        diagnose(workOrderId);
        int reservedBefore = jdbcTemplate.queryForObject(
                "SELECT reserved_stock FROM sf_inventory WHERE spare_part_id = 6002 AND warehouse_code = 'WH-EAST'",
                Integer.class);
        String requestA = "REQ-" + UUID.randomUUID();
        String requestB = "REQ-" + UUID.randomUUID();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (String requestNo : List.of(requestA, requestB)) {
                tasks.add(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return reserveResponse(workOrderId, 6002L, "WH-EAST", 3, requestNo)
                            .getStatusCode().value();
                });
            }
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> task : tasks) {
                futures.add(executor.submit(task));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(10, TimeUnit.SECONDS));
            }
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        } finally {
            executor.shutdownNow();
        }

        Integer reservedAfter = jdbcTemplate.queryForObject(
                "SELECT reserved_stock FROM sf_inventory WHERE spare_part_id = 6002 AND warehouse_code = 'WH-EAST'",
                Integer.class);
        assertThat(reservedAfter).isEqualTo(reservedBefore + 3);
        assertThat(count("sf_part_reservation", "work_order_id = " + workOrderId)).isEqualTo(1);
        assertThat(count("sf_inventory_movement",
                "work_order_id = " + workOrderId + " AND movement_type = 'RESERVE'")).isEqualTo(1);
    }

    @Test
    void cancelReleasesReservationButBlocksConsumedParts() throws Exception {
        long releasedWorkOrder = createWorkOrder(2001L, 4001L, "P2", "PRINT_QUALITY");
        dispatchAndAccept(releasedWorkOrder, 5003L, "engineer-e03");
        diagnose(releasedWorkOrder);
        int reservedBefore = jdbcTemplate.queryForObject(
                "SELECT reserved_stock FROM sf_inventory WHERE spare_part_id = 6001 AND warehouse_code = 'WH-EAST'",
                Integer.class);
        long reservationId = reserve(releasedWorkOrder, 6001L, "WH-EAST", 2);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT reserved_stock FROM sf_inventory WHERE spare_part_id = 6001 AND warehouse_code = 'WH-EAST'",
                Integer.class)).isEqualTo(reservedBefore + 2);

        JsonNode cancelled = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + releasedWorkOrder + "/cancel", cs,
                Map.of("reason", "客户取消，释放未领用备件")));
        assertThat(cancelled.path("status").asText()).isEqualTo("CANCELLED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM sf_part_reservation WHERE id = ?", String.class, reservationId))
                .isEqualTo("RELEASED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT reserved_stock FROM sf_inventory WHERE spare_part_id = 6001 AND warehouse_code = 'WH-EAST'",
                Integer.class)).isEqualTo(reservedBefore);

        long consumedWorkOrder = createWorkOrder(2001L, 4001L, "P2", "PRINT_QUALITY");
        dispatchAndAccept(consumedWorkOrder, 5003L, "engineer-e03");
        diagnose(consumedWorkOrder);
        long consumedReservation = reserve(consumedWorkOrder, 6001L, "WH-EAST", 1);
        json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/part-reservations/" + consumedReservation + "/consume", warehouse,
                Map.of("reason", "已装机领用")));
        ResponseEntity<String> blocked = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + consumedWorkOrder + "/cancel", cs,
                Map.of("reason", "尝试直接取消"));
        assertThat(blocked.getStatusCode().value()).isEqualTo(409);
        assertThat(json(blocked).path("code").asText()).isEqualTo("SF_WO_409_003");
        assertThat(workOrderStatus(consumedWorkOrder)).isEqualTo("DIAGNOSING");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM sf_part_reservation WHERE id = ?", String.class,
                consumedReservation)).isEqualTo("CONSUMED");
    }

    @Test
    void approvalDecisionIsIdempotentAndPermissionsAreEnforced() throws Exception {
        long workOrderId = createWorkOrder(2001L, 4001L, "P2", "PRINT_QUALITY");
        dispatchAndAccept(workOrderId, 5003L, "engineer-e03");
        diagnose(workOrderId);
        saveRepairRecord(workOrderId);
        JsonNode quote = createQuote(workOrderId, "300.00", "100.00", "0.00", "0.00");
        JsonNode submitted = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/quotes/" + quote.path("id").asLong() + "/submit", engineer, null));
        JsonNode task = taskFor(submitted.path("quoteNo").asText());

        ResponseEntity<String> engineerDecision = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/approval-tasks/" + task.path("taskId").asText() + "/decision", engineer,
                Map.of("action", "APPROVE"));
        assertThat(engineerDecision.getStatusCode().value()).isEqualTo(403);
        ResponseEntity<String> cusSettlement = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/settlement", cs, null);
        assertThat(cusSettlement.getStatusCode().value()).isEqualTo(403);

        JsonNode first = decide(task.path("taskId").asText(), "APPROVE", "同意");
        JsonNode second = decide(task.path("taskId").asText(), "APPROVE", "重复提交");
        assertThat(second.path("approvalNo").asText()).isEqualTo(first.path("approvalNo").asText());
        assertThat(second.path("callbackStatus").asText()).isEqualTo("DONE");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_approval_history WHERE approval_id = " +
                        "(SELECT id FROM sf_business_approval WHERE approval_no = ?)",
                Integer.class, first.path("approvalNo").asText())).isEqualTo(2);
    }

    @Test
    void failedApprovalCallbackCanBeRetriedAfterBusinessStateIsRestored() throws Exception {
        long workOrderId = createWorkOrder(2001L, 4001L, "P2", "PRINT_QUALITY");
        dispatchAndAccept(workOrderId, 5003L, "engineer-e03");
        diagnose(workOrderId);
        saveRepairRecord(workOrderId);
        JsonNode quote = createQuote(workOrderId, "300.00", "100.00", "0.00", "0.00");
        long quoteId = quote.path("id").asLong();
        JsonNode submitted = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/quotes/" + quoteId + "/submit", engineer, null));
        JsonNode task = taskFor(submitted.path("quoteNo").asText());
        String taskId = task.path("taskId").asText();

        
        jdbcTemplate.update("UPDATE sf_work_order SET status = 'COMPLETED' WHERE id = ?", workOrderId);
        ResponseEntity<String> failed = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/approval-tasks/" + taskId + "/decision", manager,
                Map.of("action", "APPROVE", "comment", "触发补偿"));
        assertThat(failed.getStatusCode().value()).isEqualTo(409);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM sf_approval_callback WHERE callback_key = ?",
                String.class, taskId + ":APPROVE")).isEqualTo("FAILED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM sf_quote WHERE id = ?", String.class, quoteId))
                .isEqualTo("PENDING_APPROVAL");

        jdbcTemplate.update("UPDATE sf_work_order SET status = 'PENDING_QUOTE_APPROVAL' WHERE id = ?",
                workOrderId);
        JsonNode retried = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/approval-callbacks/" + taskId + ":APPROVE/retry", manager, null));
        assertThat(retried.path("status").asText()).isEqualTo("DONE");
        assertThat(workOrderStatus(workOrderId)).isEqualTo("REPAIRING");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT effective_flag FROM sf_quote WHERE id = ?", Boolean.class, quoteId)).isTrue();
    }

    @Test
    void cancelIsBlockedWhileQuoteApprovalIsPending() throws Exception {
        long workOrderId = createWorkOrder(2001L, 4001L, "P2", "PRINT_QUALITY");
        dispatchAndAccept(workOrderId, 5003L, "engineer-e03");
        diagnose(workOrderId);
        saveRepairRecord(workOrderId);
        JsonNode quote = createQuote(workOrderId, "300.00", "100.00", "0.00", "0.00");
        json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/quotes/" + quote.path("id").asLong() + "/submit", engineer, null));
        assertThat(workOrderStatus(workOrderId)).isEqualTo("PENDING_QUOTE_APPROVAL");

        ResponseEntity<String> blocked = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/cancel", cs,
                Map.of("reason", "审批中尝试取消"));
        assertThat(blocked.getStatusCode().value()).isEqualTo(409);
        assertThat(json(blocked).path("code").asText()).isEqualTo("SF_WO_409_003");
        assertThat(workOrderStatus(workOrderId)).isEqualTo("PENDING_QUOTE_APPROVAL");
    }

    private long createWorkOrder(Long customerId, Long customerProductId,
                                 String priority, String faultCategory) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", customerId);
        body.put("customerProductId", customerProductId);
        body.put("rawDescription", "P4 演示报修：" + UUID.randomUUID());
        body.put("reportedFault", "设备故障");
        body.put("source", "PHONE");
        body.put("prioritySuggested", priority);
        body.put("faultCategory", faultCategory);
        ResponseEntity<String> request = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests", cs, body);
        assertThat(request.getStatusCode().value()).isEqualTo(200);
        long requestId = json(request).path("id").asLong();
        ResponseEntity<String> workOrder = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/service-requests/" + requestId + "/confirm", cs,
                Map.of("priorityConfirmed", priority));
        assertThat(workOrder.getStatusCode().value()).isEqualTo(200);
        return json(workOrder).path("id").asLong();
    }

    private void dispatchAndAccept(long workOrderId, Long engineerId, String engineerUsername)
            throws Exception {
        ResponseEntity<String> dispatched = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/dispatch", dispatcher,
                Map.of("mode", "MANUAL", "engineerId", engineerId));
        assertThat(dispatched.getStatusCode().value()).isEqualTo(200);
        ResponseEntity<String> accepted = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/accept", login(engineerUsername), null);
        assertThat(accepted.getStatusCode().value()).isEqualTo(200);
    }

    private void diagnose(long workOrderId) throws Exception {
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/diagnosis", engineer,
                Map.of("diagnosisNote", "检查发现需更换备件"));
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(workOrderStatus(workOrderId)).isEqualTo("DIAGNOSING");
    }

    private void saveRepairRecord(long workOrderId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("causeCategory", "HARDWARE");
        body.put("causeNote", "定影组件老化");
        body.put("repairAction", "更换定影组件并测试");
        body.put("repairResult", "打印质量恢复正常");
        body.put("usedParts", false);
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/repair-record", engineer, body);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(json(response).path("completedAt").asText()).isNotBlank();
    }

    private long reserve(long workOrderId, Long partId, String warehouseCode, int quantity)
            throws Exception {
        ResponseEntity<String> response = reserveResponse(workOrderId, partId, warehouseCode,
                quantity, "REQ-" + UUID.randomUUID());
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return json(response).path("id").asLong();
    }

    private ResponseEntity<String> reserveResponse(long workOrderId, Long partId,
                                                   String warehouseCode, int quantity,
                                                   String requestNo) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestNo", requestNo);
        body.put("sparePartId", partId);
        body.put("warehouseCode", warehouseCode);
        body.put("quantity", quantity);
        body.put("reason", "维修需要");
        return TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/part-reservations", engineer, body);
    }

    private JsonNode createQuote(long workOrderId, String parts, String labor,
                                 String other, String discount) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("partsAmount", new BigDecimal(parts));
        body.put("laborAmount", new BigDecimal(labor));
        body.put("otherAmount", new BigDecimal(other));
        body.put("discountAmount", new BigDecimal(discount));
        body.put("items", List.of(Map.of(
                "itemType", "LABOR", "quantity", 1,
                "unitPrice", new BigDecimal(labor), "description", "维修工时")));
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId + "/quotes", engineer, body);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return json(response);
    }

    private JsonNode taskFor(String quoteNo) throws Exception {
        ResponseEntity<String> response = TestHttp.get(restTemplate, objectMapper,
                "/api/v1/approval-tasks", manager);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        for (JsonNode task : json(response)) {
            if (quoteNo.equals(task.path("businessNo").asText())) {
                return task;
            }
        }
        throw new AssertionError("未找到报价审批任务：" + quoteNo);
    }

    private JsonNode decide(String taskId, String action, String comment) throws Exception {
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/approval-tasks/" + taskId + "/decision", manager,
                Map.of("action", action, "comment", comment));
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return json(response);
    }

    private String workOrderStatus(long workOrderId) throws Exception {
        ResponseEntity<String> response = TestHttp.get(restTemplate, objectMapper,
                "/api/v1/work-orders/" + workOrderId, dispatcher);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return json(response).path("status").asText();
    }

    private int reworkCount(long workOrderId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT rework_count FROM sf_work_order WHERE id = ?", Integer.class, workOrderId);
        return count == null ? 0 : count;
    }

    private int count(String table, String where) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + where, Integer.class);
        return count == null ? 0 : count;
    }

    private String login(String username) throws Exception {
        return TestAuthHelper.login(restTemplate, objectMapper, username, devPassword());
    }

    private JsonNode json(ResponseEntity<String> response) throws Exception {
        return objectMapper.readTree(response.getBody());
    }
}