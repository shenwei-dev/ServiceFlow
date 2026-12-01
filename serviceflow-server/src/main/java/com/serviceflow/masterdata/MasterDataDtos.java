package com.serviceflow.masterdata;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class MasterDataDtos {

    private MasterDataDtos() {
    }

    public record CustomerResponse(
            Long id, String customerNo, String name, String customerType,
            String contactName, String contactPhone, String regionCode, String address,
            String status, Instant createdAt, Instant updatedAt) {
    }

    public record CustomerCreateRequest(
            @NotBlank @Size(max = 32) String customerNo,
            @NotBlank @Size(max = 200) String name,
            @NotBlank String customerType,
            @NotBlank @Size(max = 100) String contactName,
            @NotBlank @Pattern(regexp = "[0-9+\\- ]{6,20}") String contactPhone,
            @NotBlank @Size(max = 32) String regionCode,
            @NotBlank @Size(max = 500) String address,
            String status) {
    }

    public record CustomerUpdateRequest(
            @NotBlank @Size(max = 200) String name,
            @NotBlank String customerType,
            @NotBlank @Size(max = 100) String contactName,
            @NotBlank @Pattern(regexp = "[0-9+\\- ]{6,20}") String contactPhone,
            @NotBlank @Size(max = 32) String regionCode,
            @NotBlank @Size(max = 500) String address,
            @NotBlank String status) {
    }

    public record CustomerProductResponse(
            Long id, Long customerId, Long productModelId,
            String modelCode, String modelName, String serialNo,
            LocalDate purchaseDate, LocalDate deliveryDate, Integer warrantyMonths,
            LocalDate extendedWarrantyEnd, String regionCode, String status,
            Instant createdAt, Instant updatedAt) {
    }

    public record CustomerProductCreateRequest(
            @NotNull Long productModelId,
            @NotBlank @Size(max = 128) String serialNo,
            LocalDate purchaseDate,
            LocalDate deliveryDate,
            @Min(0) Integer warrantyMonths,
            LocalDate extendedWarrantyEnd,
            String status) {
    }

    public record ProductModelResponse(
            Long id, String modelCode, String modelName, String category, String brand,
            Integer defaultWarrantyMonths, String status, Instant createdAt, Instant updatedAt) {
    }

    public record ProductModelCreateRequest(
            @NotBlank @Size(max = 64) String modelCode,
            @NotBlank @Size(max = 200) String modelName,
            @NotBlank @Size(max = 64) String category,
            @NotBlank @Size(max = 64) String brand,
            @NotNull @Min(1) Integer defaultWarrantyMonths,
            String status) {
    }

    public record EngineerResponse(
            Long id, Long userId, String engineerNo, String engineerName, String regionCode,
            Integer maxActiveOrders, Integer activeOrderCount, String employmentStatus,
            Boolean acceptingOrders, Instant createdAt, Instant updatedAt) {
    }

    public record EngineerSkillResponse(
            String productCategory, String skillType, String skillLevel, Boolean certified) {
    }

    public record SparePartResponse(
            Long id, String partCode, String partName, String specification, String unit,
            String status, List<InventoryResponse> inventories,
            Instant createdAt, Instant updatedAt) {
    }

    public record SparePartCreateRequest(
            @NotBlank @Size(max = 64) String partCode,
            @NotBlank @Size(max = 200) String partName,
            @Size(max = 200) String specification,
            @NotBlank @Size(max = 32) String unit,
            String status) {
    }

    public record InventoryResponse(
            String warehouseCode, Long sparePartId, Integer onHandStock, Integer reservedStock,
            Integer availableStock, Integer version) {
    }

    public record PartCompatibilityResponse(
            Long productModelId, String modelCode, String modelName,
            Boolean compatible, String note) {
    }
}
