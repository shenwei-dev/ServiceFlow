package com.serviceflow.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

public final class TestHttp {

    private TestHttp() {
    }

    public static ResponseEntity<String> request(TestRestTemplate restTemplate, ObjectMapper objectMapper,
                                                 HttpMethod method, String path, String token,
                                                 Object body) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        String payload = body == null ? null : objectMapper.writeValueAsString(body);
        return restTemplate.exchange(path, method, new HttpEntity<>(payload, headers), String.class);
    }

    public static ResponseEntity<String> get(TestRestTemplate restTemplate, ObjectMapper objectMapper,
                                             String path, String token) throws Exception {
        return request(restTemplate, objectMapper, HttpMethod.GET, path, token, null);
    }

    public static ResponseEntity<String> post(TestRestTemplate restTemplate, ObjectMapper objectMapper,
                                              String path, String token, Object body) throws Exception {
        return request(restTemplate, objectMapper, HttpMethod.POST, path, token, body);
    }

    public static ResponseEntity<String> put(TestRestTemplate restTemplate, ObjectMapper objectMapper,
                                             String path, String token, Object body) throws Exception {
        return request(restTemplate, objectMapper, HttpMethod.PUT, path, token, body);
    }
}
