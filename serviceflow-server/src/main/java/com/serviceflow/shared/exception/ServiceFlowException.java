package com.serviceflow.shared.exception;

import com.serviceflow.shared.api.ApiError;

import java.util.List;

public class ServiceFlowException extends RuntimeException {

    private final ErrorCode errorCode;
    private final List<ApiError.FieldViolation> details;

    public ServiceFlowException(ErrorCode errorCode, String message) {
        this(errorCode, message, List.of());
    }

    public ServiceFlowException(ErrorCode errorCode, String message, List<ApiError.FieldViolation> details) {
        super(message);
        this.errorCode = errorCode;
        this.details = details == null ? List.of() : List.copyOf(details);
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public List<ApiError.FieldViolation> details() {
        return details;
    }
}
