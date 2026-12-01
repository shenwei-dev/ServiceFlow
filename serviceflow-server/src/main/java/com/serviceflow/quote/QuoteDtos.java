package com.serviceflow.quote;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class QuoteDtos {

    private QuoteDtos() {
    }

    public record QuoteItemRequest(
            @NotBlank String itemType,
            String sourceRef,
            @NotNull @Min(1) Integer quantity,
            @NotNull @DecimalMin("0.00") BigDecimal unitPrice,
            String description) {
    }

    public record QuoteRequest(
            @NotNull @DecimalMin("0.00") BigDecimal partsAmount,
            @NotNull @DecimalMin("0.00") BigDecimal laborAmount,
            @NotNull @DecimalMin("0.00") BigDecimal otherAmount,
            @NotNull @DecimalMin("0.00") BigDecimal discountAmount,
            @Valid List<QuoteItemRequest> items) {
    }

    public record QuoteItemResponse(
            Long id, String itemType, String sourceRef, Integer quantity,
            BigDecimal unitPrice, BigDecimal amount, String description) {
    }

    public record QuoteResponse(
            Long id, String quoteNo, Long workOrderId, Integer version,
            BigDecimal partsAmount, BigDecimal laborAmount, BigDecimal otherAmount,
            BigDecimal totalAmount, BigDecimal discountAmount, BigDecimal payableAmount,
            String warrantyStatus, String status, Boolean effectiveFlag,
            String submittedBy, Instant createdAt, List<QuoteItemResponse> items) {
    }
}