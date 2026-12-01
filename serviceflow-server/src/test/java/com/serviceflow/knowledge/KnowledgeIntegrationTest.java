package com.serviceflow.knowledge;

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
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class KnowledgeIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    private String manager;
    private String engineer;
    private String cs;
    private String warehouse;

    @BeforeEach
    void setUp() throws Exception {
        manager = login("manager01");
        engineer = login("engineer-e01");
        cs = login("cs01");
        warehouse = login("warehouse01");
    }

    @Test
    void ingestSearchAskAndRefusalUseRealRetrieval() throws Exception {
        String token = token("ingest");
        JsonNode document = createDocument(null, "定影组件更换-" + token, "MANUAL",
                "# 定影组件更换\n故障：打印出现纵向黑带。\n原因：定影膜磨损。\n"
                        + "处理：更换定影组件并打印测试页。唯一标记 " + token + "。", null);
        assertThat(document.path("status").asText()).isEqualTo("INDEXED");
        assertThat(document.path("current").asBoolean()).isTrue();
        assertThat(document.path("chunkCount").asInt()).isGreaterThan(0);
        long documentId = document.path("id").asLong();

        JsonNode search = search("定影组件 黑带 " + token, 5, null, engineer);
        assertThat(search.path("results")).isNotEmpty();
        assertThat(search.path("results").findValuesAsText("documentId"))
                .contains(String.valueOf(documentId));
        assertThat(search.path("results").get(0).path("score").asDouble()).isGreaterThan(0.0);

        JsonNode ask = ask("定影组件老化导致黑带怎么处理 " + token, 5, null, cs);
        assertThat(ask.path("refused").asBoolean()).isFalse();
        assertThat(ask.path("aiEnabled").asBoolean()).isFalse();
        assertThat(ask.path("mode").asText()).isEqualTo("EXTRACTIVE");
        assertThat(ask.path("answer").asText()).contains("原文摘录");
        assertThat(ask.path("citations")).isNotEmpty();
        assertThat(ask.path("citations").findValuesAsText("documentId"))
                .contains(String.valueOf(documentId));

        String noHit = "量子纠缠拓扑超导" + token;
        JsonNode refused = ask(noHit, 5, null, cs);
        assertThat(refused.path("refused").asBoolean()).isTrue();
        assertThat(refused.path("mode").asText()).isEqualTo("REFUSAL");
        assertThat(refused.path("answer").asText()).contains("没有足够依据");
        assertThat(refused.path("citations")).isEmpty();

        JsonNode logs = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/knowledge/queries?page=1&size=20", manager));
        assertThat(logs.path("items").findValuesAsText("queryNo"))
                .contains(ask.path("queryNo").asText());
    }

    @Test
    void idempotentIngestAndNewVersionSupersedesOldVectors() throws Exception {
        String docNo = "KD-TEST-" + token("version");
        String alpha = "alpha" + token("a");
        String beta = "beta" + token("b");
        JsonNode first = createDocument(docNo, "版本文档-" + alpha, "MANUAL",
                "# 版本一\n第一版内容包含 " + alpha + "，用于验证版本控制。", null);
        assertThat(first.path("version").asInt()).isEqualTo(1);
        assertThat(first.path("current").asBoolean()).isTrue();
        long firstId = first.path("id").asLong();

        JsonNode duplicate = createDocument(docNo, "版本文档-" + alpha, "MANUAL",
                "# 版本一\n第一版内容包含 " + alpha + "，用于验证版本控制。", null);
        assertThat(duplicate.path("id").asLong()).isEqualTo(firstId);
        assertThat(duplicate.path("idempotent").asBoolean()).isTrue();

        JsonNode second = createDocument(docNo, "版本文档-" + beta, "MANUAL",
                "# 版本二\n第二版内容包含 " + beta + "，旧版本应被替代。", null);
        assertThat(second.path("version").asInt()).isEqualTo(2);
        assertThat(second.path("current").asBoolean()).isTrue();

        JsonNode old = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/knowledge/documents/" + firstId, manager));
        assertThat(old.path("status").asText()).isEqualTo("SUPERSEDED");
        assertThat(old.path("current").asBoolean()).isFalse();

        JsonNode betaSearch = search(beta, 5, null, manager);
        assertThat(betaSearch.path("results").findValuesAsText("documentId"))
                .contains(String.valueOf(second.path("id").asLong()));
        JsonNode alphaSearch = search(alpha, 5, null, manager);
        assertThat(alphaSearch.path("results").findValuesAsText("documentId"))
                .doesNotContain(String.valueOf(firstId));
    }

    @Test
    void archiveRemovesFromRetrievalAndReindexRestoresActiveDocument() throws Exception {
        String token = token("archive");
        JsonNode document = createDocument(null, "归档测试-" + token, "FAQ",
                "# 归档测试\n包含唯一标记 " + token + "。", null);
        long documentId = document.path("id").asLong();
        assertThat(search("归档测试 " + token, 5, null, manager)
                .path("results").findValuesAsText("documentId"))
                .contains(String.valueOf(documentId));

        JsonNode archived = json(TestHttp.request(restTemplate, objectMapper, HttpMethod.DELETE,
                "/api/v1/knowledge/documents/" + documentId, manager, null));
        assertThat(archived.path("status").asText()).isEqualTo("ARCHIVED");
        assertThat(search("归档测试 " + token, 5, null, manager)
                .path("results").findValuesAsText("documentId"))
                .doesNotContain(String.valueOf(documentId));

        ResponseEntity<String> reindexArchived = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/knowledge/documents/" + documentId + "/reindex", manager, null);
        assertThat(reindexArchived.getStatusCode().value()).isEqualTo(409);
        assertThat(json(reindexArchived).path("code").asText()).isEqualTo("SF_KNOWLEDGE_409_001");

        String activeToken = token("reindex");
        JsonNode active = createDocument(null, "重建测试-" + activeToken, "FAQ",
                "# 重建测试\n包含唯一标记 " + activeToken + "。", null);
        JsonNode reindexed = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/knowledge/documents/" + active.path("id").asLong() + "/reindex",
                manager, null));
        assertThat(reindexed.path("status").asText()).isEqualTo("INDEXED");
        assertThat(reindexed.path("chunkCount").asInt()).isEqualTo(active.path("chunkCount").asInt());
    }

    @Test
    void regionScopeAndPermissionsAreEnforced() throws Exception {
        String token = token("region");
        JsonNode document = createDocument(null, "华北知识-" + token, "SOP",
                "# 华北校准\n仅华北区域可见的唯一标记 " + token + "。", "CN-NORTH");
        long documentId = document.path("id").asLong();

        assertThat(search(token, 5, null, engineer).path("results").findValuesAsText("documentId"))
                .doesNotContain(String.valueOf(documentId));
        assertThat(search(token, 5, null, manager).path("results").findValuesAsText("documentId"))
                .contains(String.valueOf(documentId));

        ResponseEntity<String> hidden = TestHttp.get(restTemplate, objectMapper,
                "/api/v1/knowledge/documents/" + documentId, engineer);
        assertThat(hidden.getStatusCode().value()).isEqualTo(404);

        ResponseEntity<String> forbiddenCreate = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/knowledge/documents", engineer,
                Map.of("title", "越权文档", "docType", "FAQ", "content", "越权内容"));
        assertThat(forbiddenCreate.getStatusCode().value()).isEqualTo(403);

        ResponseEntity<String> unauthorized = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/knowledge/search", null, Map.of("query", "定影"));
        assertThat(unauthorized.getStatusCode().value()).isEqualTo(401);

        ResponseEntity<String> warehouseSearch = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/knowledge/search", warehouse, Map.of("query", "定影", "topK", 3));
        assertThat(warehouseSearch.getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void reindexPendingIndexesSeedDocuments() throws Exception {
        JsonNode result = json(TestHttp.post(restTemplate, objectMapper,
                "/api/v1/knowledge/reindex-pending", manager, null));
        assertThat(result.path("indexed").asInt()).isGreaterThanOrEqualTo(23);

        JsonNode search = search("定影组件更换手册", 5, "MANUAL", manager);
        assertThat(search.path("results").findValuesAsText("docNo"))
                .contains("KD-MANUAL-001");
    }

    @Test
    void chunkPaginationAndDocumentListAreBounded() throws Exception {
        String token = token("paging");
        StringBuilder content = new StringBuilder("# 长文档\n");
        for (int i = 1; i <= 24; i++) {
            content.append("第").append(i).append("段包含唯一标记 ").append(token)
                    .append("，用于验证切片数量与分页边界，内容需要足够长以产生多个切片，")
                    .append("并确保超过默认切片大小。\n\n");
        }
        JsonNode document = createDocument(null, "分页测试-" + token, "MANUAL",
                content.toString(), null);
        long documentId = document.path("id").asLong();
        assertThat(document.path("chunkCount").asInt()).isGreaterThan(1);

        JsonNode chunks = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/knowledge/documents/" + documentId + "/chunks?page=1&size=2", manager));
        assertThat(chunks.path("items")).hasSize(2);
        assertThat(chunks.path("total").asInt()).isEqualTo(document.path("chunkCount").asInt());

        JsonNode list = json(TestHttp.get(restTemplate, objectMapper,
                "/api/v1/knowledge/documents?page=1&size=10&docType=MANUAL&keyword=" + token,
                manager));
        assertThat(list.path("total").asInt()).isGreaterThanOrEqualTo(1);
    }

    private JsonNode createDocument(String docNo, String title, String docType,
                                    String content, String region) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        if (docNo != null) {
            body.put("docNo", docNo);
        }
        body.put("title", title);
        body.put("docType", docType);
        body.put("sourceType", "TEXT");
        body.put("content", content);
        body.put("summary", "集成测试文档");
        if (region != null) {
            body.put("regionCode", region);
        }
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/knowledge/documents", manager, body);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return json(response);
    }

    private JsonNode search(String query, int topK, String docType, String token) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", query);
        body.put("topK", topK);
        if (docType != null) {
            body.put("docType", docType);
        }
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/knowledge/search", token, body);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return json(response);
    }

    private JsonNode ask(String question, int topK, String docType, String token) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("question", question);
        body.put("topK", topK);
        if (docType != null) {
            body.put("docType", docType);
        }
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/knowledge/ask", token, body);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return json(response);
    }

    private static String token(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    private String login(String username) throws Exception {
        return TestAuthHelper.login(restTemplate, objectMapper, username, devPassword());
    }

    private JsonNode json(ResponseEntity<String> response) throws Exception {
        return objectMapper.readTree(response.getBody());
    }
}