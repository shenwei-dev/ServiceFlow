package com.serviceflow.servicerequest;

import com.serviceflow.shared.api.ApiError;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;


public final class ServiceRequestEnums {

    private ServiceRequestEnums() {
    }

    public enum ServiceRequestStatus { DRAFT, SUBMITTED, CONVERTED, CANCELLED }

    public enum Priority { P1, P2, P3, P4 }

    public enum FaultCategory {
        PRINT_QUALITY, PAPER_JAM, POWER_FAILURE, SCAN_FAILURE,
        NETWORK_FAILURE, MECHANICAL_DAMAGE, CONSUMABLE, OTHER
    }

    public enum Source { PHONE, EMAIL, WEB, ON_SITE, SYSTEM }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static String canonical(Class<? extends Enum> type, String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return ((Enum) Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT))).name();
        } catch (IllegalArgumentException ex) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED, field + " 取值不合法",
                    List.of(new ApiError.FieldViolation(field,
                            "允许的取值：" + Arrays.toString(type.getEnumConstants()))));
        }
    }
}
