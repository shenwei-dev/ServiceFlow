package com.serviceflow.shared.exception;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.serviceflow.shared.web.TraceContext;
import com.serviceflow.shared.web.TraceIdFilter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        ObjectMapper webMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mockMvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(webMapper))
                .setValidator(validator)
                .addFilters(new TraceIdFilter())
                .build();
    }

    @Test
    void businessExceptionReturnsUnifiedErrorWithTraceIdAndUtcTimestamp() throws Exception {
        String body = mockMvc.perform(get("/probe/business"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SF_COMMON_400_002"))
                .andExpect(jsonPath("$.message").value("非法业务操作"))
                .andExpect(jsonPath("$.details").isArray())
                .andExpect(header().exists(TraceContext.HEADER))
                .andReturn().getResponse().getContentAsString();

        assertThat(Instant.parse(objectMapper.readTree(body).path("timestamp").asText())).isNotNull();
        assertThat(objectMapper.readTree(body).path("traceId").asText()).isNotBlank();
    }

    @Test
    void clientSuppliedTraceIdIsPreserved() throws Exception {
        mockMvc.perform(get("/probe/business").header(TraceContext.HEADER, "client-trace-001"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(TraceContext.HEADER, "client-trace-001"))
                .andExpect(jsonPath("$.traceId").value("client-trace-001"));
    }

    @Test
    void validationErrorReturnsFieldDetails() throws Exception {
        mockMvc.perform(post("/probe/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SF_COMMON_400_001"))
                .andExpect(jsonPath("$.details[0].field").value("name"))
                .andExpect(jsonPath("$.details[0].reason").exists());
    }

    @Test
    void invalidJsonDoesNotLeakInternalDetails() throws Exception {
        mockMvc.perform(post("/probe/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SF_COMMON_400_002"));
    }

    @Test
    void unsupportedMethodReturnsControlledErrorCode() throws Exception {
        mockMvc.perform(post("/probe/business"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("SF_COMMON_405_001"));
    }

    @Test
    void unexpectedExceptionNeverLeaksStackTraceOrSqlToClient() throws Exception {
        String body = mockMvc.perform(get("/probe/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("SF_COMMON_500_001"))
                .andExpect(jsonPath("$.message").value("服务内部错误，请稍后重试或联系管理员"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("SECRET_SQL_FRAGMENT", "IllegalStateException", "at com.serviceflow");
    }

    @RestController
    static class ProbeController {

        @GetMapping("/probe/business")
        public String business() {
            throw new ServiceFlowException(ErrorCode.INVALID_REQUEST, "非法业务操作");
        }

        @GetMapping("/probe/unexpected")
        public String unexpected() {
            throw new IllegalStateException("SECRET_SQL_FRAGMENT should never reach the client");
        }

        @PostMapping("/probe/validate")
        public String validate(@Valid @RequestBody ProbeRequest request) {
            return request.name();
        }
    }

    public record ProbeRequest(@NotBlank String name) {
    }
}
