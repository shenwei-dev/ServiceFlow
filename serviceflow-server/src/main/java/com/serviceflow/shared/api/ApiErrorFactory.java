package com.serviceflow.shared.api;

import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.web.TraceContext;

import java.time.Instant;
import java.util.List;

public final class ApiErrorFactory {

    private ApiErrorFactory() {
    }

    public static ApiError of(ErrorCode errorCode, String message) {
        return of(errorCode, message, List.of());
    }

    public static ApiError of(ErrorCode errorCode, String message,
                              List<ApiError.FieldViolation> details) {
        return new ApiError(
                errorCode.code(),
                message,
                details == null ? List.of() : details,
                TraceContext.current(),
                Instant.now());
    }
}
