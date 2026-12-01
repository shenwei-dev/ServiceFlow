package com.serviceflow.audit;

import java.time.Instant;

public record AuditLogResponse(
        Long id,
        String operator,
        String action,
        String resource,
        String resourceId,
        String result,
        String paramsMasked,
        String traceId,
        String ip,
        Instant createdAt) {
}
