package com.serviceflow.knowledge;

import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;

import java.util.Locale;

public final class KnowledgeEnums {

    private KnowledgeEnums() {
    }

    public enum DocType {
        MANUAL, SOP, WARRANTY_POLICY, HISTORICAL_WORK_ORDER, FAQ, OTHER
    }

    public enum DocStatus {
        PENDING, INDEXED, FAILED, SUPERSEDED, ARCHIVED
    }

    public enum QueryMode {
        EXTRACTIVE, LLM, REFUSAL
    }

    public static <E extends Enum<E>> E canonical(Class<E> type, String value, String field) {
        if (value == null || value.isBlank()) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED, field + " 不能为空");
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED,
                    field + " 取值不合法：" + value);
        }
    }
}