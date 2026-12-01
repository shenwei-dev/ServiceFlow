package com.serviceflow.audit;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.audit.entity.AuditLogEntity;
import com.serviceflow.audit.mapper.AuditLogMapper;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.shared.api.PageResponse;
import com.serviceflow.shared.api.PageSpec;
import com.serviceflow.shared.util.Times;
import com.serviceflow.shared.web.TraceContext;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Service
public class AuditService {

    private static final int MAX_PARAMS_LENGTH = 1900;

    private final AuditLogMapper auditLogMapper;
    private final ObjectMapper objectMapper;
    private final PageSpec pageSpec;

    public AuditService(AuditLogMapper auditLogMapper, ObjectMapper objectMapper, PageSpec pageSpec) {
        this.auditLogMapper = auditLogMapper;
        this.objectMapper = objectMapper;
        this.pageSpec = pageSpec;
    }

    public void recordCurrent(String action, String resource, String resourceId,
                              String result, Object maskedParams) {
        record(currentUsername(), action, resource, resourceId, result, maskedParams);
    }

    public void record(String operator, String action, String resource, String resourceId,
                       String result, Object maskedParams) {
        AuditLogEntity entity = new AuditLogEntity();
        entity.setOperator(operator == null ? "anonymous" : operator);
        entity.setAction(action);
        entity.setResource(resource);
        entity.setResourceId(resourceId);
        entity.setResult(result);
        entity.setParamsMasked(serialize(maskedParams));
        entity.setTraceId(TraceContext.current());
        entity.setIp(currentIp());
        entity.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
        auditLogMapper.insert(entity);
    }

    public PageResponse<AuditLogResponse> list(int page, int size) {
        pageSpec.validate(page, size);
        IPage<AuditLogEntity> result = auditLogMapper.selectPage(
                new Page<>(page, size),
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AuditLogEntity>()
                        .orderByDesc(AuditLogEntity::getId));
        List<AuditLogResponse> items = result.getRecords().stream().map(this::toResponse).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    private AuditLogResponse toResponse(AuditLogEntity entity) {
        return new AuditLogResponse(
                entity.getId(), entity.getOperator(), entity.getAction(), entity.getResource(),
                entity.getResourceId(), entity.getResult(), entity.getParamsMasked(),
                entity.getTraceId(), entity.getIp(), Times.toInstantUtc(entity.getCreatedAt()));
    }

    private String serialize(Object maskedParams) {
        if (maskedParams == null) {
            return null;
        }
        try {
            String json = objectMapper.writeValueAsString(maskedParams);
            if (json.length() > MAX_PARAMS_LENGTH) {
                return json.substring(0, MAX_PARAMS_LENGTH) + "...(truncated)";
            }
            return json;
        } catch (JsonProcessingException ex) {
            return "<not-serializable>";
        }
    }

    private static String currentUsername() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.username();
        }
        return "anonymous";
    }

    private static String currentIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest().getRemoteAddr();
        }
        return null;
    }
}
