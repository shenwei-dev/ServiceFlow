package com.serviceflow.health;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.support.AbstractIntegrationTest;
import com.serviceflow.support.TestAuthHelper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class HealthEndpointIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Flyway flyway;

    @Test
    void versionedMigrationIsReallyApplied() {
        Integer rowCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sf_baseline_probe WHERE probe_key = ?",
                Integer.class, "P0_BASELINE");
        assertThat(rowCount).isEqualTo(1);
        assertThat(flyway.info().current().getVersion().toString()).isEqualTo("11");
    }

    @Test
    void customHealthReportsRealDatabaseUpAndUnavailableRedisAsDegraded() throws Exception {
        ResponseEntity<String> response = restTemplate.getForEntity("/api/v1/health", String.class);
        JsonNode body = objectMapper.readTree(response.getBody());

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(body.path("status").asText()).isEqualTo("DEGRADED");
        assertThat(body.path("service").asText()).isEqualTo("serviceflow-server");
        assertThat(body.path("components").path("database").path("status").asText()).isEqualTo("UP");
        assertThat(body.path("components").path("database").path("detail").asText())
                .startsWith("Flyway V");
        assertThat(body.path("components").path("redis").path("status").asText()).isEqualTo("DOWN");
        assertThat(body.path("traceId").asText()).isNotBlank();
        assertThat(Instant.parse(body.path("timestamp").asText())).isNotNull();
        assertThat(response.getHeaders().getFirst("X-Trace-Id")).isNotBlank();
    }

    @Test
    void actuatorHealthExposesRealComponentStatus() throws Exception {
        ResponseEntity<String> response = restTemplate.getForEntity("/actuator/health", String.class);
        JsonNode body = objectMapper.readTree(response.getBody());

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(body.path("status").asText()).isEqualTo("DOWN");
        assertThat(body.path("components").path("db").path("status").asText()).isEqualTo("UP");
        assertThat(body.path("components").path("redis").path("status").asText()).isEqualTo("DOWN");
    }

    @Test
    void unknownApiPathReturnsUnifiedErrorResponse() throws Exception {
        String token = TestAuthHelper.login(restTemplate, objectMapper, "admin", devPassword());
        ResponseEntity<String> response = restTemplate.exchange(
                "/api/v1/no-such-endpoint", HttpMethod.GET,
                new HttpEntity<>(TestAuthHelper.authHeaders(token)), String.class);
        JsonNode body = objectMapper.readTree(response.getBody());

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(body.path("code").asText()).isEqualTo("SF_COMMON_404_001");
        assertThat(body.path("traceId").asText()).isNotBlank();
        assertThat(Instant.parse(body.path("timestamp").asText())).isNotNull();
    }
}
