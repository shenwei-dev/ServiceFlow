package com.serviceflow.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.Map;

public final class TestAuthHelper {

    private TestAuthHelper() {
    }

    public static String login(TestRestTemplate restTemplate, ObjectMapper objectMapper,
                               String username, String password) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", password));
        ResponseEntity<String> response = restTemplate.postForEntity(
                "/api/v1/auth/login", new HttpEntity<>(body, headers), String.class);
        if (response.getStatusCode().value() != 200 || response.getBody() == null) {
            throw new IllegalStateException("登录失败: " + response.getStatusCode());
        }
        JsonNode token = objectMapper.readTree(response.getBody()).path("accessToken");
        if (token.isMissingNode() || token.asText().isBlank()) {
            throw new IllegalStateException("登录响应缺少 accessToken");
        }
        return token.asText();
    }

    public static HttpHeaders authHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return headers;
    }
}
