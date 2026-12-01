package com.serviceflow.parts;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public final class PartDtos {

    private PartDtos() {
    }

    public record ReserveRequest(
            @NotBlank String requestNo,
            @NotNull Long sparePartId,
            @NotBlank String warehouseCode,
            @NotNull @Min(1) @Max(999) Integer quantity,
            String reason) {
    }

    public record ActionRequest(String reason) {
    }

    public record ReservationResponse(
            Long id, String requestNo, Long workOrderId, Long sparePartId,
            String warehouseCode, Integer quantity, String status, String reason,
            Instant expiresAt, Instant createdAt) {
    }

    public record MovementResponse(
            Long id, String businessNo, Long workOrderId, Long sparePartId,
            String warehouseCode, String movementType, Integer quantityDelta,
            Integer onHandBefore, Integer onHandAfter, Integer reservedBefore,
            Integer reservedAfter, String operator, Instant createdAt) {
    }
}