package com.serviceflow.settlement;

import java.math.BigDecimal;
import java.time.Instant;

public final class SettlementDtos {

    private SettlementDtos() {
    }

    public record SettlementRequest(String paymentReference) {
    }

    public record SettlementResponse(
            Long id, String settlementNo, Long workOrderId, Long quoteId, Integer quoteVersion,
            BigDecimal receivableAmount, BigDecimal discountAmount, BigDecimal receivedAmount,
            String simulatedPaymentNo, String status, Boolean simulated, Instant createdAt) {
    }
}