package com.serviceflow.workorder.warranty;

import java.util.List;

public record WarrantyEvaluation(
        WarrantyStatus status,
        String basis,
        List<String> missingInformation) {
}
