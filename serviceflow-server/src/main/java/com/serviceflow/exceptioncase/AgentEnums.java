package com.serviceflow.exceptioncase;

public final class AgentEnums {

    private AgentEnums() {
    }

    public enum RunStatus {
        RUNNING,
        COMPLETED,
        DEGRADED,
        FAILED,
        TIMEOUT
    }

    public enum StepStatus {
        SUCCESS,
        ERROR,
        SKIPPED
    }

    public enum ToolName {
        WORK_ORDER,
        SLA,
        ENGINEER_CANDIDATES,
        SPARE_INVENTORY,
        KNOWLEDGE_SEARCH
    }
}