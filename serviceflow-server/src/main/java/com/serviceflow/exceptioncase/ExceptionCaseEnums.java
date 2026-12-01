package com.serviceflow.exceptioncase;


public final class ExceptionCaseEnums {

    private ExceptionCaseEnums() {
    }

    public enum ExceptionType { NO_AVAILABLE_ENGINEER, PART_SHORTAGE }

    public enum ExceptionStatus { OPEN, ACKNOWLEDGED, CLOSED }

    public enum Severity { LOW, MEDIUM, HIGH }
}
