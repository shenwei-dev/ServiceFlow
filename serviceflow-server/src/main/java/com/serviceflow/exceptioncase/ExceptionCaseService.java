package com.serviceflow.exceptioncase;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.exceptioncase.entity.ExceptionCaseEntity;
import com.serviceflow.exceptioncase.mapper.ExceptionCaseMapper;
import com.serviceflow.repair.WorkOrderLifecycleService;
import com.serviceflow.shared.api.PageResponse;
import com.serviceflow.shared.api.PageSpec;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import com.serviceflow.workorder.mapper.WorkOrderMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class ExceptionCaseService {

    private final ExceptionCaseMapper exceptionCaseMapper;
    private final WorkOrderMapper workOrderMapper;
    private final WorkOrderLifecycleService lifecycleService;
    private final DataScopeResolver dataScope;
    private final PageSpec pageSpec;
    private final AgentRunService agentRunService;
    private final ObjectMapper objectMapper;

    public ExceptionCaseService(ExceptionCaseMapper exceptionCaseMapper,
                                WorkOrderMapper workOrderMapper,
                                WorkOrderLifecycleService lifecycleService,
                                DataScopeResolver dataScope,
                                PageSpec pageSpec,
                                AgentRunService agentRunService,
                                ObjectMapper objectMapper) {
        this.exceptionCaseMapper = exceptionCaseMapper;
        this.workOrderMapper = workOrderMapper;
        this.lifecycleService = lifecycleService;
        this.dataScope = dataScope;
        this.pageSpec = pageSpec;
        this.agentRunService = agentRunService;
        this.objectMapper = objectMapper;
    }

    public PageResponse<AgentDtos.ExceptionCaseRow> list(int page, int size, Long workOrderId,
                                                         String status, String exceptionType) {
        pageSpec.validate(page, size);
        LambdaQueryWrapper<ExceptionCaseEntity> wrapper = new LambdaQueryWrapper<ExceptionCaseEntity>()
                .orderByDesc(ExceptionCaseEntity::getId);
        if (workOrderId != null) {
            lifecycleService.requireInScope(workOrderId);
            wrapper.eq(ExceptionCaseEntity::getWorkOrderId, workOrderId);
        } else {
            List<Long> visibleWorkOrderIds = visibleWorkOrderIds();
            if (visibleWorkOrderIds != null) {
                if (visibleWorkOrderIds.isEmpty()) {
                    return PageResponse.of(List.of(), page, size, 0);
                }
                wrapper.in(ExceptionCaseEntity::getWorkOrderId, visibleWorkOrderIds);
            }
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(ExceptionCaseEntity::getStatus, status.trim().toUpperCase());
        }
        if (exceptionType != null && !exceptionType.isBlank()) {
            wrapper.eq(ExceptionCaseEntity::getExceptionType, exceptionType.trim().toUpperCase());
        }
        IPage<ExceptionCaseEntity> result = exceptionCaseMapper.selectPage(new Page<>(page, size), wrapper);
        List<AgentDtos.ExceptionCaseRow> items = result.getRecords().stream()
                .map(this::toRow)
                .toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    public AgentDtos.ExceptionCaseDetail detail(Long exceptionCaseId) {
        ExceptionCaseEntity exceptionCase = agentRunService.requireCase(exceptionCaseId);
        return toDetail(exceptionCase, agentRunService.latestRun(exceptionCaseId));
    }

    public List<AgentDtos.AgentRunResponse> runs(Long exceptionCaseId) {
        agentRunService.requireCase(exceptionCaseId);
        return agentRunService.listRuns(exceptionCaseId);
    }

    public AgentDtos.AgentRunResponse runAgent(Long exceptionCaseId) {
        return agentRunService.run(exceptionCaseId);
    }

    public AgentDtos.ExceptionCaseDetail acknowledge(Long exceptionCaseId) {
        ExceptionCaseEntity exceptionCase = agentRunService.requireCase(exceptionCaseId);
        if ("CLOSED".equals(exceptionCase.getStatus())) {
            throw new ServiceFlowException(ErrorCode.EXCEPTION_INVALID_STATE, "已关闭异常不能再次确认");
        }
        if (!"ACKNOWLEDGED".equals(exceptionCase.getStatus())) {
            AuthenticatedUser user = dataScope.current();
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            exceptionCase.setStatus("ACKNOWLEDGED");
            exceptionCase.setAcknowledgedAt(now);
            exceptionCase.setAcknowledgedBy(user.username());
            exceptionCase.setUpdatedAt(now);
            exceptionCaseMapper.updateById(exceptionCase);
        }
        return toDetail(exceptionCase, agentRunService.latestRun(exceptionCaseId));
    }

    public AgentDtos.ExceptionCaseDetail close(Long exceptionCaseId, AgentDtos.CloseRequest request) {
        ExceptionCaseEntity exceptionCase = agentRunService.requireCase(exceptionCaseId);
        if ("CLOSED".equals(exceptionCase.getStatus())) {
            throw new ServiceFlowException(ErrorCode.EXCEPTION_INVALID_STATE, "异常案例已关闭");
        }
        if (!"ACKNOWLEDGED".equals(exceptionCase.getStatus())) {
            throw new ServiceFlowException(ErrorCode.EXCEPTION_INVALID_STATE, "请先确认异常案例再关闭");
        }
        String conclusion = request.conclusion().trim();
        AuthenticatedUser user = dataScope.current();
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        exceptionCase.setStatus("CLOSED");
        exceptionCase.setHumanConclusion(conclusion);
        exceptionCase.setCloseReason(request.closeReason() == null || request.closeReason().isBlank()
                ? conclusion : request.closeReason().trim());
        exceptionCase.setClosedAt(now);
        exceptionCase.setClosedBy(user.username());
        exceptionCase.setUpdatedAt(now);
        exceptionCaseMapper.updateById(exceptionCase);
        return toDetail(exceptionCase, agentRunService.latestRun(exceptionCaseId));
    }

    


    private List<Long> visibleWorkOrderIds() {
        AuthenticatedUser user = dataScope.current();
        if (user.allRegions() && !user.isEngineer()) {
            return null;
        }
        LambdaQueryWrapper<WorkOrderEntity> wrapper = new LambdaQueryWrapper<>();
        if (!user.allRegions()) {
            wrapper.in(WorkOrderEntity::getRegionCode, user.regions());
        }
        if (user.isEngineer()) {
            wrapper.eq(WorkOrderEntity::getCurrentEngineerId, user.userId());
        }
        return workOrderMapper.selectList(wrapper).stream()
                .map(WorkOrderEntity::getId)
                .distinct()
                .toList();
    }

    private AgentDtos.ExceptionCaseRow toRow(ExceptionCaseEntity entity) {
        String latestRunStatus = agentRunService.latestRunStatus(entity.getId());
        return new AgentDtos.ExceptionCaseRow(
                entity.getId(), entity.getExceptionNo(), entity.getWorkOrderId(),
                entity.getExceptionType(), entity.getTriggerReason(), entity.getStatus(),
                entity.getSeverity(), entity.getAgentRunId(), entity.getHumanConclusion(),
                entity.getCloseReason(), latestRunStatus,
                entity.getCreatedAt(), entity.getUpdatedAt());
    }

    private AgentDtos.ExceptionCaseDetail toDetail(ExceptionCaseEntity entity,
                                                   AgentDtos.AgentRunResponse latestRun) {
        return new AgentDtos.ExceptionCaseDetail(
                entity.getId(), entity.getExceptionNo(), entity.getWorkOrderId(),
                entity.getExceptionType(), entity.getTriggerReason(), entity.getStatus(),
                entity.getSeverity(), entity.getAgentRunId(), entity.getHumanConclusion(),
                entity.getCloseReason(), readContext(entity.getContextJson()),
                entity.getAcknowledgedBy(), entity.getAcknowledgedAt(),
                entity.getClosedBy(), entity.getClosedAt(),
                entity.getCreatedAt(), entity.getUpdatedAt(), latestRun);
    }

    private Map<String, Object> readContext(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception ex) {
            return Map.of();
        }
    }
}