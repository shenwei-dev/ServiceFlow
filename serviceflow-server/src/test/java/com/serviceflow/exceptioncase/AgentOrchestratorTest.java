package com.serviceflow.exceptioncase;

import com.serviceflow.aiassist.AiDtos;
import com.serviceflow.dispatch.DispatchDtos;
import com.serviceflow.exceptioncase.entity.ExceptionCaseEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentOrchestratorTest {

    @Test
    void respectsMaxStepsAndMarksDegraded() {
        AgentProperties properties = new AgentProperties();
        properties.setMaxSteps(2);
        properties.setTimeoutSeconds(5);
        AgentOrchestrator orchestrator = new AgentOrchestrator(successToolbox(), properties);

        AgentOrchestrator.AgentOutcome outcome = orchestrator.execute(caseEntity("NO_AVAILABLE_ENGINEER"));

        assertThat(outcome.status()).isEqualTo(AgentEnums.RunStatus.DEGRADED);
        assertThat(outcome.steps()).hasSize(2);
        assertThat(outcome.steps()).extracting(step -> step.tool().name())
                .containsExactly("WORK_ORDER", "SLA");
    }

    @Test
    void timesOutWhenToolExceedsTotalDeadline() {
        AgentProperties properties = new AgentProperties();
        properties.setMaxSteps(6);
        properties.setTimeoutSeconds(1);
        AgentToolbox slow = (tool, exceptionCase) -> {
            try {
                Thread.sleep(1200);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return new AgentToolbox.ToolExecution(tool, AgentEnums.StepStatus.SUCCESS,
                    "slow", Map.of("tool", tool.name()), Map.of("available", true), 1200);
        };
        AgentOrchestrator orchestrator = new AgentOrchestrator(slow, properties);

        AgentOrchestrator.AgentOutcome outcome = orchestrator.execute(caseEntity("PART_SHORTAGE"));

        assertThat(outcome.status()).isEqualTo(AgentEnums.RunStatus.TIMEOUT);
        assertThat(outcome.steps()).hasSize(1);
        assertThat(outcome.confidence()).isLessThan(BigDecimal.valueOf(0.6));
    }

    @Test
    void recommendsTopCandidateForNoEngineerException() {
        AgentProperties properties = new AgentProperties();
        AgentOrchestrator orchestrator = new AgentOrchestrator(successToolbox(), properties);

        AgentOrchestrator.AgentOutcome outcome = orchestrator.execute(caseEntity("NO_AVAILABLE_ENGINEER"));

        assertThat(outcome.status()).isEqualTo(AgentEnums.RunStatus.COMPLETED);
        assertThat(outcome.recommendation()).contains("张工");
        assertThat(outcome.recommendedActions()).isNotEmpty();
        assertThat(outcome.riskLevel()).isEqualTo("MEDIUM");
        assertThat(outcome.knowledgeRefs()).hasSize(1);
    }

    @Test
    void recommendsAlternativePartForShortage() {
        AgentProperties properties = new AgentProperties();
        AgentOrchestrator orchestrator = new AgentOrchestrator(successToolbox(), properties);

        AgentOrchestrator.AgentOutcome outcome = orchestrator.execute(caseEntity("PART_SHORTAGE"));

        assertThat(outcome.status()).isEqualTo(AgentEnums.RunStatus.COMPLETED);
        assertThat(outcome.conclusion()).contains("PART-B");
        assertThat(outcome.recommendation()).contains("PART-A");
        assertThat(outcome.recommendedActions()).anyMatch(action -> action.contains("调拨"));
    }

    private AgentToolbox successToolbox() {
        return (tool, exceptionCase) -> switch (tool) {
            case WORK_ORDER -> new AgentToolbox.ToolExecution(tool, AgentEnums.StepStatus.SUCCESS,
                    "work order", Map.of("tool", tool.name()),
                    Map.of("status", "PENDING_ASSIGNMENT", "priority", "P2",
                            "regionCode", "NORTH"), 1);
            case SLA -> new AgentToolbox.ToolExecution(tool, AgentEnums.StepStatus.SUCCESS,
                    "sla", Map.of("tool", tool.name()),
                    Map.of("available", true, "responseStatus", "NORMAL",
                            "resolutionStatus", "NORMAL"), 1);
            case ENGINEER_CANDIDATES -> new AgentToolbox.ToolExecution(tool, AgentEnums.StepStatus.SUCCESS,
                    "candidates", Map.of("tool", tool.name()),
                    Map.of("candidates", List.of(new DispatchDtos.CandidateResponse(
                            9001L, "E9001", "张工", "NORTH", "SENIOR", true,
                            0, 4, 95, List.of("技能匹配")))), 1);
            case SPARE_INVENTORY -> new AgentToolbox.ToolExecution(tool, AgentEnums.StepStatus.SUCCESS,
                    "inventory", Map.of("tool", tool.name()),
                    Map.of("requestedPartCode", "PART-B", "requestedAvailable", 0,
                            "requestedQuantity", 1, "requestedSufficient", false,
                            "alternatives", List.of(Map.of("partCode", "PART-A",
                                    "warehouseCode", "WH-NORTH", "available", 8))), 1);
            case KNOWLEDGE_SEARCH -> new AgentToolbox.ToolExecution(tool, AgentEnums.StepStatus.SUCCESS,
                    "knowledge", Map.of("tool", tool.name()),
                    Map.of("refs", List.of(new AiDtos.KnowledgeRef("C1", "KD-1", "异常处置手册",
                            1, 1, "调拨或改约", BigDecimal.valueOf(0.8)))), 1);
        };
    }

    private ExceptionCaseEntity caseEntity(String exceptionType) {
        ExceptionCaseEntity entity = new ExceptionCaseEntity();
        entity.setId(1L);
        entity.setWorkOrderId(2L);
        entity.setExceptionType(exceptionType);
        entity.setTriggerReason("测试异常");
        return entity;
    }
}