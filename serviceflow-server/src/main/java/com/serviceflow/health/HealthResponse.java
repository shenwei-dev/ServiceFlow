package com.serviceflow.health;

import java.time.Instant;
import java.util.Map;

public record HealthResponse(
        HealthStatus status,
        String service,
        Instant timestamp,
        String traceId,
        Map<String, HealthComponent> components) {
}
