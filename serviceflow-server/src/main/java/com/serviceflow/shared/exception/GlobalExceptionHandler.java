package com.serviceflow.shared.exception;

import com.serviceflow.shared.api.ApiError;
import com.serviceflow.shared.api.ApiErrorFactory;
import com.serviceflow.shared.web.TraceContext;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;




@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String GENERIC_ERROR_MESSAGE = "服务内部错误，请稍后重试或联系管理员";

    @ExceptionHandler(ServiceFlowException.class)
    public ResponseEntity<ApiError> handleServiceFlow(ServiceFlowException ex) {
        return build(ex.errorCode(), ex.getMessage(), ex.details());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex) {
        List<ApiError.FieldViolation> details = ex.getBindingResult().getFieldErrors().stream()
                .map(fieldError -> new ApiError.FieldViolation(fieldError.getField(), safeReason(fieldError)))
                .toList();
        return build(ErrorCode.VALIDATION_FAILED, "请求参数校验失败", details);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> handleConstraintViolation(ConstraintViolationException ex) {
        List<ApiError.FieldViolation> details = ex.getConstraintViolations().stream()
                .map(violation -> new ApiError.FieldViolation(
                        violation.getPropertyPath().toString(), violation.getMessage()))
                .toList();
        return build(ErrorCode.VALIDATION_FAILED, "请求参数校验失败", details);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiError> handleInvalidRequest(Exception ex) {
        return build(ErrorCode.INVALID_REQUEST, "请求格式或参数类型不合法", List.of());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> handleMethodNotAllowed(HttpRequestMethodNotSupportedException ex) {
        return build(ErrorCode.METHOD_NOT_ALLOWED, "请求方法不被支持", List.of());
    }

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public ResponseEntity<ApiError> handleNotFound(Exception ex) {
        return build(ErrorCode.NOT_FOUND, "请求资源不存在", List.of());
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ApiError> handleDuplicateKey(DuplicateKeyException ex) {
        return build(ErrorCode.CONFLICT, "业务唯一约束冲突", List.of());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccessDenied(AccessDeniedException ex) {
        return build(ErrorCode.FORBIDDEN, "无权限执行该操作", List.of());
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiError> handleAuthentication(AuthenticationException ex) {
        return build(ErrorCode.UNAUTHORIZED, "认证失败", List.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex) {
        String traceId = TraceContext.current();
        log.error("Unhandled exception, traceId={}", traceId, ex);
        return build(ErrorCode.INTERNAL_ERROR, GENERIC_ERROR_MESSAGE, List.of());
    }

    private static String safeReason(FieldError fieldError) {
        return fieldError.getDefaultMessage() == null ? "取值不合法" : fieldError.getDefaultMessage();
    }

    private static ResponseEntity<ApiError> build(ErrorCode errorCode, String message,
                                                  List<ApiError.FieldViolation> details) {
        return ResponseEntity.status(errorCode.httpStatus())
                .body(ApiErrorFactory.of(errorCode, message, details));
    }
}
