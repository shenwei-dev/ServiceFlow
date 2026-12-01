package com.serviceflow.masterdata;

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
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class P1MasterDataIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void customerCrudMasksSensitiveFieldsAndWritesMaskedAudit() throws Exception {
        String admin = login("admin");
        String customerNo = unique("CUS-IT-");
        ResponseEntity<String> created = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/customers", admin, customerPayload(customerNo, "SMB", "ACTIVE"));
        JsonNode body = json(created);

        assertThat(created.getStatusCode().value()).isEqualTo(200);
        assertThat(body.path("contactPhone").asText()).isEqualTo("139****0001");
        assertThat(body.path("address").asText()).endsWith("****")
                .doesNotContain("集成测试-01");
        assertThat(body.path("createdAt").asText()).endsWith("Z");
        assertThat(body.path("status").asText()).isEqualTo("ACTIVE");

        long id = body.path("id").asLong();
        JsonNode fetched = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/customers/" + id, admin));
        assertThat(fetched.path("contactPhone").asText()).isEqualTo("139****0001");

        ResponseEntity<String> updated = TestHttp.put(restTemplate, objectMapper,
                "/api/v1/customers/" + id, admin, customerUpdatePayload("INACTIVE"));
        assertThat(updated.getStatusCode().value()).isEqualTo(200);
        assertThat(json(updated).path("status").asText()).isEqualTo("INACTIVE");

        ResponseEntity<String> duplicate = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/customers", admin, customerPayload(customerNo, "SMB", "ACTIVE"));
        assertThat(duplicate.getStatusCode().value()).isEqualTo(409);
        assertThat(json(duplicate).path("code").asText()).isEqualTo("SF_COMMON_409_001");

        String maskedParams = jdbcTemplate.queryForObject(
                "SELECT params_masked FROM sf_audit_log WHERE action = 'CREATE' " +
                        "AND resource = 'CUSTOMER' AND result = 'SUCCESS' ORDER BY id DESC LIMIT 1",
                String.class);
        assertThat(maskedParams).contains("139****0001").doesNotContain("13900000001");
    }

    @Test
    void invalidEnumReturnsFieldLevelValidationDetails() throws Exception {
        String admin = login("admin");
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/customers", admin, customerPayload(unique("CUS-IT-"), "BOGUS", "ACTIVE"));
        JsonNode body = json(response);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(body.path("code").asText()).isEqualTo("SF_COMMON_400_001");
        assertThat(body.path("details").get(0).path("field").asText()).isEqualTo("customerType");
    }

    @Test
    void unifiedPaginationIsEnforcedAndOversizedPageIsRejected() throws Exception {
        String admin = login("admin");
        JsonNode page = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/customers?page=1&size=2", admin));

        assertThat(page.path("page").asInt()).isEqualTo(1);
        assertThat(page.path("size").asInt()).isEqualTo(2);
        assertThat(page.path("items").size()).isEqualTo(2);
        assertThat(page.path("total").asLong()).isGreaterThanOrEqualTo(6);
        assertThat(page.path("totalPages").asLong()).isGreaterThanOrEqualTo(3);
        assertThat(page.path("truncated").asBoolean()).isTrue();

        ResponseEntity<String> tooLarge = TestHttp.get(restTemplate, objectMapper,
                "/api/v1/customers?page=1&size=101", admin);
        assertThat(tooLarge.getStatusCode().value()).isEqualTo(400);
        assertThat(json(tooLarge).path("code").asText()).isEqualTo("SF_COMMON_400_001");
    }

    @Test
    void dispatcherAndEngineerDataScopesAreEnforced() throws Exception {
        String east = login("dispatcher-east");
        JsonNode eastCustomers = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/customers?page=1&size=50", east));

        assertThat(eastCustomers.path("total").asLong()).isEqualTo(2);
        for (JsonNode item : items(eastCustomers)) {
            assertThat(item.path("regionCode").asText()).isEqualTo("CN-EAST");
        }
        assertThat(outOfScope(east, "/api/v1/customers/2003")).isEqualTo(404);
        assertThat(outOfScope(login("dispatcher-north"), "/api/v1/customers/2001")).isEqualTo(404);

        String engineer = login("engineer-e01");
        JsonNode engineers = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/engineers?page=1&size=50", engineer));
        assertThat(engineers.path("total").asLong()).isEqualTo(1);
        assertThat(engineers.path("items").get(0).path("engineerNo").asText())
                .isEqualTo("ENG-DEMO-001");

        assertThat(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/engineers/5001", engineer).getStatusCode().value()).isEqualTo(200);
        assertThat(outOfScope(engineer, "/api/v1/engineers/5002")).isEqualTo(404);
        assertThat(outOfScope(engineer, "/api/v1/engineers/5002/skills")).isEqualTo(404);
        JsonNode ownSkills = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/engineers/5001/skills?page=1&size=20", engineer));
        assertThat(ownSkills.path("total").asLong()).isEqualTo(2);
    }

    @Test
    void backendEnforcesRolePermissions() throws Exception {
        String dispatcher = login("dispatcher-east");
        ResponseEntity<String> customerWrite = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/customers", dispatcher, customerPayload(unique("CUS-IT-"), "SMB", "ACTIVE"));
        assertThat(customerWrite.getStatusCode().value()).isEqualTo(403);
        assertThat(json(customerWrite).path("code").asText()).isEqualTo("SF_AUTH_403_001");

        String engineer = login("engineer-e01");
        ResponseEntity<String> partWrite = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/spare-parts", engineer, sparePartPayload(unique("PART-IT-")));
        assertThat(partWrite.getStatusCode().value()).isEqualTo(403);
        assertThat(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/audit-logs", engineer).getStatusCode().value()).isEqualTo(403);

        String admin = login("admin");
        ResponseEntity<String> modelWrite = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/product-models", admin, productModelPayload(unique("PM-IT-")));
        assertThat(modelWrite.getStatusCode().value()).isEqualTo(200);

        String warehouse = login("warehouse01");
        ResponseEntity<String> warehouseWrite = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/spare-parts", warehouse, sparePartPayload(unique("PART-IT-")));
        assertThat(warehouseWrite.getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void serialNumberIsUniqueWithinProductModelScopeAndFailureIsAudited() throws Exception {
        String cs = login("cs01");
        String serial = unique("SN-IT-");
        ResponseEntity<String> first = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/customers/2001/products", cs,
                customerProductPayload(3001L, serial));
        assertThat(first.getStatusCode().value()).isEqualTo(200);
        assertThat(json(first).path("modelCode").asText()).isEqualTo("PM-DEMO-001");

        ResponseEntity<String> duplicate = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/customers/2001/products", cs,
                customerProductPayload(3001L, serial));
        assertThat(duplicate.getStatusCode().value()).isEqualTo(409);
        assertThat(json(duplicate).path("code").asText()).isEqualTo("SF_COMMON_409_001");

        ResponseEntity<String> otherModel = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/customers/2001/products", cs,
                customerProductPayload(3002L, serial));
        assertThat(otherModel.getStatusCode().value()).isEqualTo(200);

        JsonNode list = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/customers/2001/products?page=1&size=50", cs));
        assertThat(list.path("items").size()).isGreaterThanOrEqualTo(4);
        long withSerial = StreamSupport.stream(list.path("items").spliterator(), false)
                .filter(item -> serial.equals(item.path("serialNo").asText())).count();
        assertThat(withSerial).isEqualTo(2);

        Integer failedAudits = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_audit_log WHERE action = 'CREATE' " +
                        "AND resource = 'CUSTOMER_PRODUCT' AND result = 'FAILED'", Integer.class);
        assertThat(failedAudits).isGreaterThanOrEqualTo(1);
    }

    @Test
    void sparePartInventoryAndCompatibilityComeFromRealTables() throws Exception {
        String warehouse = login("warehouse01");
        JsonNode parts = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/spare-parts?page=1&size=50", warehouse));
        JsonNode part = findItem(parts, "partCode", "PART-DEMO-001");
        assertThat(part).isNotNull();
        JsonNode inventory = part.path("inventories").get(0);
        assertThat(inventory.path("onHandStock").asInt()).isEqualTo(12);
        assertThat(inventory.path("reservedStock").asInt()).isEqualTo(2);
        assertThat(inventory.path("availableStock").asInt()).isEqualTo(10);

        JsonNode compatibilities = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/spare-parts/6001/compatibilities?page=1&size=50", warehouse));
        assertThat(findItem(compatibilities, "modelCode", "PM-DEMO-001")).isNotNull();

        JsonNode stock = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/inventory?sparePartId=6001&page=1&size=20", warehouse));
        assertThat(stock.path("items").get(0).path("availableStock").asInt()).isEqualTo(10);

        JsonNode models = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/product-models?page=1&size=50", login("engineer-e01")));
        assertThat(models.path("total").asLong()).isGreaterThanOrEqualTo(8);
    }

    @Test
    void auditLogsAreReadableWithPermission() throws Exception {
        String admin = login("admin");
        JsonNode logs = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/audit-logs?page=1&size=50", admin));
        assertThat(logs.path("total").asLong()).isGreaterThan(0);
        assertThat(logs.path("items").get(0).path("traceId").asText()).isNotBlank();
        assertThat(logs.path("items").get(0).path("createdAt").asText()).endsWith("Z");
    }

    private String login(String username) throws Exception {
        return TestAuthHelper.login(restTemplate, objectMapper, username, devPassword());
    }

    private JsonNode json(ResponseEntity<String> response) throws Exception {
        return objectMapper.readTree(response.getBody());
    }

    private int outOfScope(String token, String path) throws Exception {
        return TestHttp.get(restTemplate, objectMapper, path, token).getStatusCode().value();
    }

    private static String unique(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 8);
    }

    private static List<JsonNode> items(JsonNode body) {
        return StreamSupport.stream(body.path("items").spliterator(), false).toList();
    }

    private static JsonNode findItem(JsonNode body, String field, String value) {
        return items(body).stream()
                .filter(item -> value.equals(item.path(field).asText()))
                .findFirst().orElse(null);
    }

    private static Map<String, Object> customerPayload(String customerNo, String customerType,
                                                        String status) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerNo", customerNo);
        body.put("name", "演示集成测试客户");
        body.put("customerType", customerType);
        body.put("contactName", "演示联系人");
        body.put("contactPhone", "13900000001");
        body.put("regionCode", "CN-IT");
        body.put("address", "演示地址-集成测试-01");
        body.put("status", status);
        return body;
    }

    private static Map<String, Object> customerUpdatePayload(String status) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "演示集成测试客户-已更新");
        body.put("customerType", "ENTERPRISE");
        body.put("contactName", "演示联系人-乙");
        body.put("contactPhone", "13900000002");
        body.put("regionCode", "CN-IT");
        body.put("address", "演示地址-集成测试-02");
        body.put("status", status);
        return body;
    }

    private static Map<String, Object> productModelPayload(String modelCode) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("modelCode", modelCode);
        body.put("modelName", "演示集成测试型号");
        body.put("category", "PRINTER");
        body.put("brand", "DEMO-BRAND");
        body.put("defaultWarrantyMonths", 24);
        body.put("status", "ACTIVE");
        return body;
    }

    private static Map<String, Object> sparePartPayload(String partCode) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("partCode", partCode);
        body.put("partName", "演示集成测试备件");
        body.put("specification", "IT-SPEC");
        body.put("unit", "件");
        body.put("status", "ACTIVE");
        return body;
    }

    private static Map<String, Object> customerProductPayload(Long productModelId, String serialNo) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("productModelId", productModelId);
        body.put("serialNo", serialNo);
        body.put("status", "ACTIVE");
        return body;
    }
}
