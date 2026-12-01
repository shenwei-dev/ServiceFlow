package com.serviceflow.evaluation;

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

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class P8EvaluationIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void goldenDatasetsAreReadableAndPermissioned() throws Exception {
        String manager = login("manager01");
        JsonNode datasets = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/evaluations/datasets", manager));
        assertThat(datasets.size()).isGreaterThanOrEqualTo(3);
        assertThat(datasets.findValuesAsText("datasetKey"))
                .contains("GOLDEN_TRIAGE_V1", "GOLDEN_RAG_V1", "GOLDEN_AGENT_V1");

        JsonNode triage = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/evaluations/datasets/GOLDEN_TRIAGE_V1", manager));
        assertThat(triage.path("suiteType").asText()).isEqualTo("TRIAGE");
        assertThat(triage.path("cases")).hasSize(6);
        assertThat(triage.path("cases").get(0).path("expected").path("priority").asText())
                .isEqualTo("P1");

        assertThat(getStatus("/api/v1/evaluations/datasets", login("cs01"))).isEqualTo(403);
        assertThat(getStatus("/api/v1/evaluations/datasets", login("engineer-e01"))).isEqualTo(403);
        assertThat(getStatus("/api/v1/evaluations/datasets", login("admin"))).isEqualTo(200);

        ResponseEntity<String> missing = TestHttp.get(restTemplate, objectMapper,
                "/api/v1/evaluations/datasets/NOT_FOUND", manager);
        assertThat(missing.getStatusCode().value()).isEqualTo(404);
        assertThat(json(missing).path("code").asText()).isEqualTo("SF_EVAL_404_001");

        String emptyKey = "P8_EMPTY_" + UUID.randomUUID().toString().replace("-", "");
        jdbcTemplate.update("""
                INSERT INTO sf_eval_dataset
                (dataset_key, name, suite_type, version, description, case_count, status, created_by, created_at, updated_at)
                VALUES (?, '空评测集', 'TRIAGE', 'P8-TEST', '无启用用例', 0, 'ACTIVE', 'test',
                        CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3))
                """, emptyKey);
        ResponseEntity<String> empty = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/evaluations/runs", manager, Map.of("datasetKey", emptyKey));
        assertThat(empty.getStatusCode().value()).isEqualTo(400);
        assertThat(json(empty).path("code").asText()).isEqualTo("SF_EVAL_400_001");
    }

    @Test
    void triageAndAgentGoldenSetsProduceRealMetrics() throws Exception {
        String manager = login("manager01");
        JsonNode triage = postRun(manager, "GOLDEN_TRIAGE_V1");
        assertThat(triage.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(triage.path("passedCases").asInt()).isEqualTo(6);
        assertThat(triage.path("failedCases").asInt()).isZero();
        assertThat(triage.path("metrics").path("categoryAccuracy").asDouble()).isEqualTo(1.0);
        assertThat(triage.path("metrics").path("priorityAccuracy").asDouble()).isEqualTo(1.0);
        assertThat(triage.path("metrics").path("passRate").asDouble()).isEqualTo(1.0);
        assertThat(triage.path("results")).hasSize(6);
        for (JsonNode result : triage.path("results")) {
            assertThat(result.path("status").asText()).isEqualTo("PASSED");
            assertThat(result.path("actual").path("source").asText()).isEqualTo("RULE");
        }

        JsonNode agent = postRun(manager, "GOLDEN_AGENT_V1");
        assertThat(agent.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(agent.path("passedCases").asInt()).isEqualTo(5);
        assertThat(agent.path("metrics").path("toolCoverage").asDouble()).isEqualTo(1.0);
        assertThat(agent.path("metrics").path("actionRecall").asDouble()).isEqualTo(1.0);
        assertThat(agent.path("results")).hasSize(5);
        for (JsonNode result : agent.path("results")) {
            assertThat(result.path("status").asText()).isEqualTo("PASSED");
            assertThat(result.path("actual").path("status").asText()).isEqualTo("COMPLETED");
        }

        JsonNode runs = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/evaluations/runs?datasetKey=GOLDEN_AGENT_V1", manager));
        assertThat(runs.path("items")).isNotEmpty();
        assertThat(runs.path("items").get(0).path("runNo").asText())
                .isEqualTo(agent.path("runNo").asText());

        JsonNode detail = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/evaluations/runs/" + agent.path("runNo").asText(), manager));
        assertThat(detail.path("results")).hasSize(5);
    }

    @Test
    void ragGoldenSetUsesRealRetrievalAndRefusal() throws Exception {
        String manager = login("manager01");
        String token = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String docNo = "P8-RAG-" + token;
        JsonNode document = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/knowledge/documents", manager, Map.of(
                        "docNo", docNo,
                        "title", "定影组件更换评测-" + token,
                        "docType", "MANUAL",
                        "sourceType", "TEXT",
                        "content", "# 定影组件更换\n定影组件更换步骤：断电、拆卸旧组件、"
                                + "安装兼容组件并打印测试页。唯一标记 " + token + "。")));
        assertThat(document.path("status").asText()).isEqualTo("INDEXED");

        String datasetKey = "P8_RAG_" + token;
        jdbcTemplate.update("""
                INSERT INTO sf_eval_dataset
                (dataset_key, name, suite_type, version, description, case_count, status, created_by, created_at, updated_at)
                VALUES (?, ?, 'RAG', 'P8-TEST', 'P8 集成测试 RAG 黄金集', 2, 'ACTIVE', 'test',
                        CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3))
                """, datasetKey, "RAG 测试-" + token);
        Long datasetId = jdbcTemplate.queryForObject(
                "SELECT id FROM sf_eval_dataset WHERE dataset_key = ?", Long.class, datasetKey);

        jdbcTemplate.update("""
                INSERT INTO sf_eval_case
                (dataset_id, case_no, name, input_json, expected_json, tags, enabled, created_at)
                VALUES (?, ?, '定影组件检索', ?, ?, 'RAG', TRUE, CURRENT_TIMESTAMP(3))
                """, datasetId, "RAG-HIT-" + token,
                "{\"question\":\"定影组件更换步骤 " + token + "\",\"topK\":5}",
                "{\"docNos\":[\"" + docNo + "\"],\"shouldRefuse\":false,\"topK\":5}");
        jdbcTemplate.update("""
                INSERT INTO sf_eval_case
                (dataset_id, case_no, name, input_json, expected_json, tags, enabled, created_at)
                VALUES (?, ?, '无依据拒答', ?, ?, 'REFUSAL', TRUE, CURRENT_TIMESTAMP(3))
                """, datasetId, "RAG-REFUSE-" + token,
                "{\"question\":\"zxqv987654321 不存在的主题\",\"topK\":5}",
                "{\"docNos\":[],\"shouldRefuse\":true,\"topK\":5}");

        JsonNode run = postRun(manager, datasetKey);
        assertThat(run.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(run.path("passedCases").asInt()).isEqualTo(2);
        assertThat(run.path("metrics").path("recallAtK").asDouble()).isEqualTo(1.0);
        assertThat(run.path("metrics").path("refusalAccuracy").asDouble()).isEqualTo(1.0);
        assertThat(run.path("results")).hasSize(2);
        for (JsonNode result : run.path("results")) {
            assertThat(result.path("status").asText()).isEqualTo("PASSED");
        }
    }

    private JsonNode postRun(String token, String datasetKey) throws Exception {
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/evaluations/runs", token, Map.of("datasetKey", datasetKey));
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return json(response);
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