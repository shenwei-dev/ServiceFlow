package com.serviceflow.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.support.AbstractIntegrationTest;
import com.serviceflow.support.TestAuthHelper;
import com.serviceflow.support.TestHttp;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class P1AuthIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Flyway flyway;

    @Test
    void loginReturnsTokenAndProfile() throws Exception {
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/auth/login", null, Map.of("username", "admin", "password", devPassword()));
        JsonNode body = json(response);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(body.path("accessToken").asText()).isNotBlank();
        assertThat(body.path("tokenType").asText()).isEqualTo("Bearer");
        assertThat(body.path("expiresIn").asLong()).isPositive();
        assertThat(body.path("user").path("username").asText()).isEqualTo("admin");
        assertThat(permissions(body)).contains("admin:config", "customer:read");
    }

    @Test
    void adminDoesNotInheritApprovalPermissionButManagerHasIt() throws Exception {
        JsonNode admin = json(TestHttp.post(restTemplate, objectMapper, "/api/v1/auth/login", null,
                Map.of("username", "admin", "password", devPassword())));
        JsonNode manager = json(TestHttp.post(restTemplate, objectMapper, "/api/v1/auth/login", null,
                Map.of("username", "manager01", "password", devPassword())));

        assertThat(permissions(admin)).doesNotContain("approval:decide");
        assertThat(permissions(manager)).contains("approval:decide");
    }

    @Test
    void failedLoginReturnsUnifiedUnauthorizedError() throws Exception {
        ResponseEntity<String> response = TestHttp.post(restTemplate, objectMapper,
                "/api/v1/auth/login", null, Map.of("username", "admin", "password", "wrong-password"));
        JsonNode body = json(response);

        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(body.path("code").asText()).isEqualTo("SF_AUTH_401_001");
        assertThat(body.path("message").asText()).doesNotContain("password", "admin");
        assertThat(body.path("traceId").asText()).isNotBlank();
    }

    @Test
    void unauthenticatedBusinessApisAreRejected() throws Exception {
        for (String path : List.of("/api/v1/customers", "/api/v1/product-models",
                "/api/v1/spare-parts", "/api/v1/audit-logs")) {
            ResponseEntity<String> response = TestHttp.get(restTemplate, objectMapper, path, null);
            assertThat(response.getStatusCode().value()).isEqualTo(401);
            assertThat(json(response).path("code").asText()).isEqualTo("SF_AUTH_401_001");
        }
    }

    @Test
    void invalidBearerTokenReturnsUnifiedUnauthorizedError() throws Exception {
        ResponseEntity<String> response = TestHttp.get(restTemplate, objectMapper,
                "/api/v1/customers", "not-a-valid-jwt");
        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(json(response).path("code").asText()).isEqualTo("SF_AUTH_401_001");
    }

    @Test
    void meReturnsCurrentProfile() throws Exception {
        String token = TestAuthHelper.login(restTemplate, objectMapper,
                "dispatcher-east", devPassword());
        JsonNode body = json(TestHttp.get(restTemplate, objectMapper, "/api/v1/auth/me", token));

        assertThat(body.path("username").asText()).isEqualTo("dispatcher-east");
        assertThat(body.path("allRegions").asBoolean()).isFalse();
        assertThat(textList(body.path("regions"))).containsExactly("CN-EAST");
        assertThat(textList(body.path("roles"))).containsExactly("DISPATCHER");
    }

    @Test
    void devUsersAreInitializedFromEnvironmentWithoutPlaintextPassword() throws Exception {
        Integer activeUsers = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_user WHERE status = 'ACTIVE'", Integer.class);
        String hash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM sf_user WHERE username = 'admin'", String.class);

        assertThat(activeUsers).isEqualTo(12);
        assertThat(hash).startsWith("$2").doesNotContain(devPassword());
        assertThat(TestAuthHelper.login(restTemplate, objectMapper, "admin", devPassword())).isNotBlank();
    }

    @Test
    void seedDataIsExplicitlyMarkedAsFictional() {
        Integer fictionalDatasets = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_seed_metadata WHERE fictional = TRUE", Integer.class);
        assertThat(fictionalDatasets).isEqualTo(7);
    }

    @Test
    void allVersionedMigrationsAreApplied() {
        assertThat(flyway.info().current().getVersion().toString()).isEqualTo("11");
        Integer customerCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_customer", Integer.class);
        Integer partCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_spare_part", Integer.class);
        assertThat(customerCount).isEqualTo(6);
        assertThat(partCount).isEqualTo(10);
    }

    private JsonNode json(ResponseEntity<String> response) throws Exception {
        return objectMapper.readTree(response.getBody());
    }

    private static List<String> permissions(JsonNode body) {
        return textList(body.path("user").path("permissions"));
    }

    private static List<String> textList(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).map(JsonNode::asText).toList();
    }
}
