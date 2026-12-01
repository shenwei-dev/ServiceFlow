package com.serviceflow.servicerequest;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class ServiceRequestDtos {

    private ServiceRequestDtos() {
    }

    public record ContactSnapshot(String contactName, String contactPhone, String address) {
    }

    public record CreateRequest(
            @NotNull Long customerId,
            @NotNull Long customerProductId,
            @NotBlank @Size(max = 2000) String rawDescription,
            @NotBlank @Size(max = 500) String reportedFault,
            @NotBlank @Size(max = 32) String source,
            String prioritySuggested,
            String faultCategory,
            @Size(max = 100) String contactName,
            @Size(max = 32) String contactPhone,
            @Size(max = 500) String address) {
    }

    public record ConfirmRequest(
            @NotBlank String priorityConfirmed,
            String faultCategory,
            @Size(max = 2000) String faultDescription) {
    }

    public record Response(
            Long id,
            String requestNo,
            Long customerId,
            Long customerProductId,
            String regionCode,
            String rawDescription,
            String contactName,
            String contactPhone,
            String address,
            String reportedFault,
            String faultCategory,
            String source,
            String prioritySuggested,
            String priorityConfirmed,
            String status,
            String createdBy,
            String confirmedBy,
            Instant submittedAt,
            Instant confirmedAt,
            Instant createdAt,
            Instant updatedAt) {
    }
}
