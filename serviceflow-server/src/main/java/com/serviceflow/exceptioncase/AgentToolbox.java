package com.serviceflow.exceptioncase;

import com.serviceflow.exceptioncase.entity.ExceptionCaseEntity;




public interface AgentToolbox {

    ToolExecution execute(AgentEnums.ToolName tool, ExceptionCaseEntity exceptionCase);

    record ToolExecution(
            AgentEnums.ToolName tool,
            AgentEnums.StepStatus status,
            String summary,
            Object input,
            Object output,
            long latencyMs) {
    }
}