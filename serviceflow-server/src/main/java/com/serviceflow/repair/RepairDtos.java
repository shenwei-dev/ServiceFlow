package com.serviceflow.repair;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public final class RepairDtos {

    private RepairDtos() {
    }

    public record DiagnosisRequest(@NotBlank String diagnosisNote) {
    }

    public record RepairRecordRequest(
            @NotBlank String causeCategory,
            @NotBlank String causeNote,
            @NotBlank String repairAction,
            @NotBlank String repairResult,
            @NotNull Boolean usedParts) {
    }

    public record AcceptanceRequest(
            @NotBlank String result,
            String customerNote,
            String rejectReason) {
    }

    public record RepairRecordResponse(
            Long id, Long workOrderId, Long engineerId, String diagnosisNote,
            String causeCategory, String causeNote, String repairAction, String repairResult,
            Boolean usedParts, Instant startedAt, Instant completedAt, String confirmedBy) {
    }

    public record AcceptanceResponse(
            Long id, Long workOrderId, Integer attemptNo, Long repairRecordId,
            String result, String acceptedBy, String customerNote, String rejectReason,
            Instant acceptedAt) {
    }
}