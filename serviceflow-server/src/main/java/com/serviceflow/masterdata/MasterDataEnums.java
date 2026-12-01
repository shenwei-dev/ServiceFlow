package com.serviceflow.masterdata;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import com.serviceflow.shared.api.ApiError;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;




public final class MasterDataEnums {

    private MasterDataEnums() {
    }

    public enum CustomerType { ENTERPRISE, SMB, GOVERNMENT }

    public enum CustomerStatus { ACTIVE, INACTIVE }

    public enum ProductModelStatus { ACTIVE, DISCONTINUED }

    public enum CustomerProductStatus { ACTIVE, RETIRED }

    public enum EmploymentStatus { ACTIVE, ON_LEAVE, INACTIVE }

    public enum SparePartStatus { ACTIVE, DISCONTINUED }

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

    public static String canonicalOrDefault(Class<? extends Enum> type, String value,
                                            String defaultValue, String field) {
        String canonical = canonical(type, value, field);
        return canonical == null ? defaultValue : canonical;
    }
}
