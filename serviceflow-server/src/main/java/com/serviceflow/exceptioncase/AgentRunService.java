package com.serviceflow.exceptioncase;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.aiassist.AiDtos;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.exceptioncase.entity.AgentRunEntity;
import com.serviceflow.exceptioncase.entity.AgentStepEntity;
import com.serviceflow.exceptioncase.entity.ExceptionCaseEntity;
import com.serviceflow.exceptioncase.mapper.AgentRunMapper;
import com.serviceflow.exceptioncase.mapper.AgentStepMapper;
import com.serviceflow.exceptioncase.mapper.ExceptionCaseMapper;
import com.serviceflow.repair.WorkOrderLifecycleService;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.workorder.BusinessNumberGenerator;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Service
public class AgentRunService {

    private final ExceptionCaseMapper exceptionCaseMapper;
    private final AgentRunMapper runMapper;
    private final AgentStepMapper stepMapper;
    private final AgentOrchestrator orchestrator;
    private final AgentProperties properties;
    private final WorkOrderLifecycleService lifecycleService;
    private final DataScopeResolver dataScope;
    private final BusinessNumberGenerator numberGenerator;
    private final ObjectMapper objectMapper;

    public AgentRunService(ExceptionCaseMapper exceptionCaseMapper,
                           AgentRunMapper runMapper,
                           AgentStepMapper stepMapper,
                           AgentOrchestrator orchestrator,
                           AgentProperties properties,
                           WorkOrderLifecycleService lifecycleService,
                           DataScopeResolver dataScope,
                           BusinessNumberGenerator numberGenerator,
                           ObjectMapper objectMapper) {
        this.exceptionCaseMapper = exceptionCaseMapper;
        this.runMapper = runMapper;
        this.stepMapper = stepMapper;
        this.orchestrator = orchestrator;
        this.properties = properties;
        this.lifecycleService = lifecycleService;
        this.dataScope = dataScope;
        this.numberGenerator = numberGenerator;
        this.objectMapper = objectMapper;
    }

    public AgentDtos.AgentRunResponse run(Long exceptionCaseId) {
        if (!properties.isEnabled()) {
            throw new ServiceFlowException(ErrorCode.AGENT_DISABLED, "异常协同 Agent 已关闭");
        }
        AuthenticatedUser user = dataScope.current();
        ExceptionCaseEntity exceptionCase = requireCase(exceptionCaseId);
        if ("CLOSED".equals(exceptionCase.getStatus())) {
            throw new ServiceFlowException(ErrorCode.EXCEPTION_INVALID_STATE, "已关闭异常不能再次启动 Agent");
        }
        blockOrRecoverRunning(exceptionCaseId);

        LocalDateTime startedAt = LocalDateTime.now(ZoneOffset.UTC);
        AgentRunEntity run = new AgentRunEntity();
        run.setRunNo(numberGenerator.generate("AG", "AGENT_RUN"));
        run.setExceptionCaseId(exceptionCaseId);
        run.setWorkOrderId(exceptionCase.getWorkOrderId());
        run.setStatus(AgentEnums.RunStatus.RUNNING.name());
        run.setStepCount(0);
        run.setMaxSteps(Math.max(1, properties.getMaxSteps()));
        run.setStartedAt(startedAt);
        run.setCreatedBy(user.username());
        run.setCreatedAt(startedAt);
        runMapper.insert(run);

        AgentOrchestrator.AgentOutcome outcome;
        try {
            outcome = orchestrator.execute(exceptionCase);
        } catch (RuntimeException ex) {
            outcome = new AgentOrchestrator.AgentOutcome(
                    AgentEnums.RunStatus.FAILED, List.of(),
                    "Agent 运行失败，未取得可确认的处置建议。",
                    "建议人工核查工单、SLA、库存与派单记录。",
                    List.of("人工核查工单事实", "记录人工处置结论"),
                    List.of("Agent 执行失败"), List.of(),
                    java.math.BigDecimal.valueOf(0.2), "HIGH", "rule-agent-v1",
                    safeMessage(ex), 0);
        }

        List<AgentStepEntity> steps = persistSteps(run.getId(), outcome.steps());
        applyOutcome(run, outcome, steps.size());
        runMapper.updateById(run);

        exceptionCase.setAgentRunId(run.getId());
        exceptionCase.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
        exceptionCaseMapper.updateById(exceptionCase);
        return toResponse(run, steps);
    }

    public ExceptionCaseEntity requireCase(Long exceptionCaseId) {
        ExceptionCaseEntity exceptionCase = exceptionCaseMapper.selectById(exceptionCaseId);
        if (exceptionCase == null) {
            throw new ServiceFlowException(ErrorCode.EXCEPTION_NOT_FOUND, "异常案例不存在");
        }
        lifecycleService.requireInScope(exceptionCase.getWorkOrderId());
        return exceptionCase;
    }

    public String latestRunStatus(Long exceptionCaseId) {
        AgentRunEntity run = runMapper.selectOne(new LambdaQueryWrapper<AgentRunEntity>()
                .eq(AgentRunEntity::getExceptionCaseId, exceptionCaseId)
                .orderByDesc(AgentRunEntity::getId)
                .last("LIMIT 1"));
        return run == null ? null : run.getStatus();
    }

    public AgentDtos.AgentRunResponse latestRun(Long exceptionCaseId) {
        AgentRunEntity run = runMapper.selectOne(new LambdaQueryWrapper<AgentRunEntity>()
                .eq(AgentRunEntity::getExceptionCaseId, exceptionCaseId)
                .orderByDesc(AgentRunEntity::getId)
                .last("LIMIT 1"));
        return run == null ? null : toResponse(run, loadSteps(run.getId()));
    }

    public List<AgentDtos.AgentRunResponse> listRuns(Long exceptionCaseId) {
        return runMapper.selectList(new LambdaQueryWrapper<AgentRunEntity>()
                        .eq(AgentRunEntity::getExceptionCaseId, exceptionCaseId)
                        .orderByDesc(AgentRunEntity::getId))
                .stream()
                .map(run -> toResponse(run, loadSteps(run.getId())))
                .toList();
    }

    private void blockOrRecoverRunning(Long exceptionCaseId) {
        AgentRunEntity running = runMapper.selectOne(new LambdaQueryWrapper<AgentRunEntity>()
                .eq(AgentRunEntity::getExceptionCaseId, exceptionCaseId)
                .eq(AgentRunEntity::getStatus, AgentEnums.RunStatus.RUNNING.name())
                .orderByDesc(AgentRunEntity::getId)
                .last("LIMIT 1"));
        if (running == null) {
            return;
        }
        LocalDateTime staleBefore = LocalDateTime.now(ZoneOffset.UTC)
                .minusSeconds(Math.max(1, properties.getTimeoutSeconds()) + 30L);
        if (running.getStartedAt() != null && running.getStartedAt().isBefore(staleBefore)) {
            running.setStatus(AgentEnums.RunStatus.FAILED.name());
            running.setErrorMessage("运行超时未完成，已标记失败");
            running.setFinishedAt(LocalDateTime.now(ZoneOffset.UTC));
            runMapper.updateById(running);
            return;
        }
        throw new ServiceFlowException(ErrorCode.AGENT_RUN_IN_PROGRESS,
                "该异常已有进行中的 Agent 调查");
    }

    private List<AgentStepEntity> persistSteps(Long runId,
                                               List<AgentToolbox.ToolExecution> executions) {
        List<AgentStepEntity> steps = new ArrayList<>();
        int stepNo = 1;
        for (AgentToolbox.ToolExecution execution : executions) {
            AgentStepEntity step = new AgentStepEntity();
            step.setRunId(runId);
            step.setStepNo(stepNo++);
            step.setToolName(execution.tool().name());
            step.setStatus(execution.status().name());
            step.setInputJson(toJson(execution.input()));
            step.setOutputJson(toJson(execution.output()));
            step.setSummary(limit(execution.summary(), 1000));
            step.setLatencyMs((int) Math.min(Integer.MAX_VALUE, execution.latencyMs()));
            step.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
            stepMapper.insert(step);
            steps.add(step);
        }
        return steps;
    }

    private void applyOutcome(AgentRunEntity run, AgentOrchestrator.AgentOutcome outcome, int stepCount) {
        run.setStatus(outcome.status().name());
        run.setStepCount(stepCount);
        run.setConclusion(outcome.conclusion());
        run.setRecommendation(outcome.recommendation());
        run.setRecommendedActionsJson(toJson(outcome.recommendedActions()));
        run.setMissingInformationJson(toJson(outcome.missingInformation()));
        run.setKnowledgeRefsJson(toJson(outcome.knowledgeRefs()));
        run.setConfidence(outcome.confidence());
        run.setRiskLevel(outcome.riskLevel());
        run.setModel(outcome.model());
        run.setErrorMessage(limit(outcome.errorMessage(), 1000));
        run.setFinishedAt(LocalDateTime.now(ZoneOffset.UTC));
    }

    private List<AgentStepEntity> loadSteps(Long runId) {
        return stepMapper.selectList(new LambdaQueryWrapper<AgentStepEntity>()
                .eq(AgentStepEntity::getRunId, runId)
                .orderByAsc(AgentStepEntity::getStepNo));
    }

    private AgentDtos.AgentRunResponse toResponse(AgentRunEntity run, List<AgentStepEntity> steps) {
        List<AgentDtos.AgentStepResponse> stepResponses = steps.stream()
                .map(step -> new AgentDtos.AgentStepResponse(step.getStepNo(), step.getToolName(),
                        step.getStatus(), step.getSummary(), readJson(step.getInputJson()),
                        readJson(step.getOutputJson()), step.getLatencyMs() == null ? 0 : step.getLatencyMs()))
                .toList();
        return new AgentDtos.AgentRunResponse(run.getId(), run.getRunNo(), run.getExceptionCaseId(),
                run.getWorkOrderId(), run.getStatus(), run.getStepCount() == null ? 0 : run.getStepCount(),
                run.getMaxSteps() == null ? 0 : run.getMaxSteps(), run.getConclusion(),
                run.getRecommendation(), readStringList(run.getRecommendedActionsJson()),
                readStringList(run.getMissingInformationJson()), readRefs(run.getKnowledgeRefsJson()),
                run.getConfidence(), run.getRiskLevel(), run.getModel(), run.getErrorMessage(),
                run.getStartedAt(), run.getFinishedAt(), stepResponses);
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return null;
        }
    }

    private Object readJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (Exception ex) {
            return json;
        }
    }

    private List<String> readStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, objectMapper.getTypeFactory()
                    .constructCollectionType(List.class, String.class));
        } catch (Exception ex) {
            return List.of();
        }
    }

    private List<AiDtos.KnowledgeRef> readRefs(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, objectMapper.getTypeFactory()
                    .constructCollectionType(List.class, AiDtos.KnowledgeRef.class));
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String limit(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private String safeMessage(RuntimeException ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : limit(message, 500);
    }
}