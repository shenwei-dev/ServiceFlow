package com.serviceflow.shared.util;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

public final class Times {

    private Times() {
    }

    public static Instant toInstantUtc(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    public static Instant nowUtc() {
        return Instant.now();
    }
}
