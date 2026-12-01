package com.serviceflow.sla;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.serviceflow.shared.api.PageResponse;
import com.serviceflow.shared.api.PageSpec;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.util.Times;
import com.serviceflow.sla.entity.SlaEventEntity;
import com.serviceflow.sla.entity.SlaInstanceEntity;
import com.serviceflow.sla.entity.SlaPolicyEntity;
import com.serviceflow.sla.mapper.SlaEventMapper;
import com.serviceflow.sla.mapper.SlaInstanceMapper;
import com.serviceflow.sla.mapper.SlaPolicyMapper;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;

@Service
public class SlaService {

    private final SlaPolicyMapper policyMapper;
    private final SlaInstanceMapper instanceMapper;
    private final SlaEventMapper eventMapper;
    private final PageSpec pageSpec;

    public SlaService(SlaPolicyMapper policyMapper,
                      SlaInstanceMapper instanceMapper,
                      SlaEventMapper eventMapper,
                      PageSpec pageSpec) {
        this.policyMapper = policyMapper;
        this.instanceMapper = instanceMapper;
        this.eventMapper = eventMapper;
        this.pageSpec = pageSpec;
    }

    
    public void createForWorkOrder(WorkOrderEntity workOrder, LocalDateTime now) {
        SlaPolicyEntity policy = policy(workOrder.getPriority());
        SlaInstanceEntity entity = new SlaInstanceEntity();
        entity.setWorkOrderId(workOrder.getId());
        entity.setPriority(workOrder.getPriority());
        entity.setResponseDueAt(SlaCalculator.responseDue(
                workOrder.getSubmittedAt(), policy.getResponseMinutes()));
        entity.setResolutionDueAt(SlaCalculator.resolutionDue(
                workOrder.getSubmittedAt(), policy.getResolutionMinutes()));
        entity.setResponseStatus(SlaEnums.SlaStatus.ON_TIME.name());
        entity.setResolutionStatus(SlaEnums.SlaStatus.ON_TIME.name());
        entity.setPausedDurationSeconds(0L);
        entity.setLastEscalationLevel(0);
        entity.setVersion(0);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        instanceMapper.insert(entity);
        insertEventIfAbsent(workOrder.getId(), SlaEnums.SlaEventType.START.name(),
                "按优先级 " + workOrder.getPriority() + " 创建 SLA 实例",
                null, entity.getResolutionDueAt(), "SYSTEM",
                "START:" + workOrder.getId(), now);
    }

    public SlaDtos.SlaResponse getResponse(Long workOrderId) {
        return toResponse(require(workOrderId));
    }

    public PageResponse<SlaDtos.SlaEventResponse> events(Long workOrderId, int page, int size) {
        require(workOrderId);
        pageSpec.validate(page, size);
        IPage<SlaEventEntity> result = eventMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<SlaEventEntity>()
                        .eq(SlaEventEntity::getWorkOrderId, workOrderId)
                        .orderByDesc(SlaEventEntity::getId));
        List<SlaDtos.SlaEventResponse> items = result.getRecords().stream()
                .map(this::toEventResponse).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    
    public void recordFirstResponse(Long workOrderId, LocalDateTime now, String operator) {
        SlaInstanceEntity entity = instanceMapper.selectOne(new LambdaQueryWrapper<SlaInstanceEntity>()
                .eq(SlaInstanceEntity::getWorkOrderId, workOrderId));
        if (entity == null || entity.getFirstRespondedAt() != null) {
            return;
        }
        entity.setFirstRespondedAt(now);
        entity.setResponseStatus(SlaCalculator.isBreached(entity.getResponseDueAt(), now)
                ? SlaEnums.SlaStatus.BREACHED.name() : SlaEnums.SlaStatus.MET.name());
        entity.setUpdatedAt(now);
        instanceMapper.updateById(entity);
        insertEventIfAbsent(workOrderId, SlaEnums.SlaEventType.RESPONSE.name(),
                "首次有效接单", null, entity.getResponseDueAt(), operator,
                "RESPONSE:" + workOrderId, now);
    }

    
    public void recordResolution(Long workOrderId, LocalDateTime now, String operator) {
        SlaInstanceEntity entity = instanceMapper.selectOne(new LambdaQueryWrapper<SlaInstanceEntity>()
                .eq(SlaInstanceEntity::getWorkOrderId, workOrderId));
        if (entity == null || entity.getResolvedAt() != null) {
            return;
        }
        entity.setResolvedAt(now);
        entity.setResolutionStatus(SlaCalculator.isBreached(entity.getResolutionDueAt(), now)
                ? SlaEnums.SlaStatus.BREACHED.name() : SlaEnums.SlaStatus.MET.name());
        entity.setUpdatedAt(now);
        instanceMapper.updateById(entity);
        insertEventIfAbsent(workOrderId, SlaEnums.SlaEventType.RESOLUTION.name(),
                "首次验收通过", null, entity.getResolutionDueAt(), operator,
                "RESOLUTION:" + workOrderId, now);
    }

    
    public SlaDtos.SlaResponse pause(Long workOrderId, SlaDtos.PauseRequest request, String operator) {
        SlaInstanceEntity entity = require(workOrderId);
        SlaPolicyEntity policy = policy(entity.getPriority());
        SlaEnums.PauseType pauseType = pauseType(request.pauseType());
        if (pauseType == SlaEnums.PauseType.PARTS && !Boolean.TRUE.equals(policy.getAllowPauseOnParts())) {
            throw new ServiceFlowException(ErrorCode.SLA_INVALID_STATE,
                    "当前优先级政策不允许因备件等待暂停完成 SLA");
        }
        if (pauseType == SlaEnums.PauseType.CUSTOMER
                && !Boolean.TRUE.equals(policy.getAllowPauseOnCustomer())) {
            throw new ServiceFlowException(ErrorCode.SLA_INVALID_STATE,
                    "当前优先级政策不允许因等待客户暂停完成 SLA");
        }
        if (SlaEnums.SlaStatus.PAUSED.name().equals(entity.getResolutionStatus())) {
            throw new ServiceFlowException(ErrorCode.SLA_INVALID_STATE, "SLA 已处于暂停状态");
        }
        if (SlaEnums.SlaStatus.RESOLVED.name().equals(entity.getResolutionStatus())) {
            throw new ServiceFlowException(ErrorCode.SLA_INVALID_STATE, "已完成 SLA 不能暂停");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        entity.setResolutionStatus(SlaEnums.SlaStatus.PAUSED.name());
        entity.setPauseStartedAt(now);
        entity.setPauseReason(request.reason());
        entity.setPauseType(pauseType.name());
        entity.setUpdatedAt(now);
        instanceMapper.updateById(entity);
        insertEventIfAbsent(workOrderId, SlaEnums.SlaEventType.PAUSE.name(), request.reason(),
                entity.getResolutionDueAt(), entity.getResolutionDueAt(), operator,
                "PAUSE:" + workOrderId + ":" + now, now);
        return toResponse(entity);
    }

    
    public SlaDtos.SlaResponse resume(Long workOrderId, SlaDtos.ResumeRequest request, String operator) {
        SlaInstanceEntity entity = require(workOrderId);
        if (!SlaEnums.SlaStatus.PAUSED.name().equals(entity.getResolutionStatus())
                || entity.getPauseStartedAt() == null) {
            throw new ServiceFlowException(ErrorCode.SLA_INVALID_STATE, "SLA 未处于暂停状态");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        long pausedSeconds = Math.max(0,
                Duration.between(entity.getPauseStartedAt(), now).getSeconds());
        LocalDateTime oldDue = entity.getResolutionDueAt();
        LocalDateTime newDue = SlaCalculator.extendResolutionDue(oldDue, pausedSeconds);
        entity.setResolutionDueAt(newDue);
        entity.setPausedDurationSeconds(entity.getPausedDurationSeconds() + pausedSeconds);
        entity.setResolutionStatus(SlaCalculator.isBreached(newDue, now)
                ? SlaEnums.SlaStatus.BREACHED.name() : SlaEnums.SlaStatus.ON_TIME.name());
        entity.setPauseStartedAt(null);
        entity.setPauseReason(null);
        entity.setPauseType(null);
        entity.setUpdatedAt(now);
        instanceMapper.updateById(entity);
        insertEventIfAbsent(workOrderId, SlaEnums.SlaEventType.RESUME.name(),
                request.reason() == null ? "恢复 SLA 计时" : request.reason(),
                oldDue, newDue, operator, "RESUME:" + workOrderId + ":" + now, now);
        return toResponse(entity);
    }

    
    public SlaDtos.ScanResult scan() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        List<SlaInstanceEntity> instances = instanceMapper.selectList(
                new LambdaQueryWrapper<SlaInstanceEntity>()
                        .notIn(SlaInstanceEntity::getResolutionStatus,
                                List.of(SlaEnums.SlaStatus.RESOLVED.name()))
                        .last("LIMIT 200"));
        int responseBreached = 0;
        int resolutionBreached = 0;
        int escalations = 0;
        int duplicatesSkipped = 0;

        for (SlaInstanceEntity entity : instances) {
            SlaPolicyEntity policy = policy(entity.getPriority());
            boolean changed = false;
            boolean overdue = false;

            if (entity.getFirstRespondedAt() == null
                    && !SlaEnums.SlaStatus.BREACHED.name().equals(entity.getResponseStatus())
                    && SlaCalculator.isBreached(entity.getResponseDueAt(), now)) {
                entity.setResponseStatus(SlaEnums.SlaStatus.BREACHED.name());
                changed = true;
                overdue = true;
                responseBreached++;
                if (insertEventIfAbsent(entity.getWorkOrderId(),
                        SlaEnums.SlaEventType.RESPONSE_TIMEOUT.name(), "响应 SLA 超时",
                        entity.getResponseDueAt(), entity.getResponseDueAt(), "SYSTEM",
                        "RESPONSE_TIMEOUT:" + entity.getWorkOrderId(), now)) {
                    
                } else {
                    duplicatesSkipped++;
                }
            } else if (SlaEnums.SlaStatus.BREACHED.name().equals(entity.getResponseStatus())
                    && entity.getFirstRespondedAt() == null) {
                overdue = true;
            }

            if (entity.getResolvedAt() == null
                    && SlaEnums.SlaStatus.ON_TIME.name().equals(entity.getResolutionStatus())
                    && SlaCalculator.isBreached(entity.getResolutionDueAt(), now)) {
                entity.setResolutionStatus(SlaEnums.SlaStatus.BREACHED.name());
                changed = true;
                overdue = true;
                resolutionBreached++;
                if (!insertEventIfAbsent(entity.getWorkOrderId(),
                        SlaEnums.SlaEventType.RESOLUTION_TIMEOUT.name(), "完成 SLA 超时",
                        entity.getResolutionDueAt(), entity.getResolutionDueAt(), "SYSTEM",
                        "RESOLUTION_TIMEOUT:" + entity.getWorkOrderId(), now)) {
                    duplicatesSkipped++;
                }
            } else if (SlaEnums.SlaStatus.BREACHED.name().equals(entity.getResolutionStatus())) {
                overdue = true;
            }

            int maxLevel = policy.getMaxEscalationLevel() == null ? 0 : policy.getMaxEscalationLevel();
            int lastLevel = entity.getLastEscalationLevel() == null ? 0 : entity.getLastEscalationLevel();
            if (overdue && lastLevel < maxLevel) {
                int nextLevel = lastLevel + 1;
                String key = "ESCALATION:" + entity.getWorkOrderId() + ":" + nextLevel;
                if (insertEventIfAbsent(entity.getWorkOrderId(),
                        SlaEnums.SlaEventType.ESCALATION.name(),
                        "SLA 超时升级 第 " + nextLevel + " 级",
                        entity.getResolutionDueAt(), entity.getResolutionDueAt(), "SYSTEM", key, now)) {
                    entity.setLastEscalationLevel(nextLevel);
                    entity.setLastNotifiedAt(now);
                    escalations++;
                    changed = true;
                } else {
                    duplicatesSkipped++;
                }
            }

            if (changed) {
                entity.setUpdatedAt(now);
                instanceMapper.updateById(entity);
            }
        }
        return new SlaDtos.ScanResult(instances.size(), responseBreached,
                resolutionBreached, escalations, duplicatesSkipped);
    }

    private SlaInstanceEntity require(Long workOrderId) {
        SlaInstanceEntity entity = instanceMapper.selectOne(new LambdaQueryWrapper<SlaInstanceEntity>()
                .eq(SlaInstanceEntity::getWorkOrderId, workOrderId));
        if (entity == null) {
            throw new ServiceFlowException(ErrorCode.SLA_NOT_FOUND, "工单没有 SLA 实例");
        }
        return entity;
    }

    private SlaPolicyEntity policy(String priority) {
        SlaPolicyEntity entity = policyMapper.selectOne(new LambdaQueryWrapper<SlaPolicyEntity>()
                .eq(SlaPolicyEntity::getPriority, priority)
                .eq(SlaPolicyEntity::getStatus, "ACTIVE"));
        if (entity == null) {
            throw new ServiceFlowException(ErrorCode.SLA_POLICY_MISSING,
                    "优先级 " + priority + " 没有可用的 SLA 政策");
        }
        return entity;
    }

    private SlaEnums.PauseType pauseType(String value) {
        try {
            return SlaEnums.PauseType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException ex) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED, "pauseType 取值不合法");
        }
    }

    private boolean insertEventIfAbsent(Long workOrderId, String eventType, String reason,
                                        LocalDateTime oldDue, LocalDateTime newDue,
                                        String operator, String eventKey, LocalDateTime now) {
        Long count = eventMapper.selectCount(new LambdaQueryWrapper<SlaEventEntity>()
                .eq(SlaEventEntity::getEventKey, eventKey));
        if (count != null && count > 0) {
            return false;
        }
        SlaEventEntity event = new SlaEventEntity();
        event.setWorkOrderId(workOrderId);
        event.setEventType(eventType);
        event.setReason(reason);
        event.setOldDueAt(oldDue);
        event.setNewDueAt(newDue);
        event.setOperator(operator);
        event.setEventKey(eventKey);
        event.setCreatedAt(now);
        try {
            eventMapper.insert(event);
            return true;
        } catch (DuplicateKeyException ex) {
            return false;
        }
    }

    private SlaDtos.SlaResponse toResponse(SlaInstanceEntity e) {
        return new SlaDtos.SlaResponse(
                e.getId(), e.getWorkOrderId(), e.getPriority(),
                Times.toInstantUtc(e.getResponseDueAt()), Times.toInstantUtc(e.getResolutionDueAt()),
                Times.toInstantUtc(e.getFirstRespondedAt()), Times.toInstantUtc(e.getResolvedAt()),
                e.getResponseStatus(), e.getResolutionStatus(), e.getPausedDurationSeconds(),
                Times.toInstantUtc(e.getPauseStartedAt()), e.getPauseReason(), e.getPauseType(),
                e.getLastEscalationLevel(), Times.toInstantUtc(e.getLastNotifiedAt()), e.getVersion());
    }

    private SlaDtos.SlaEventResponse toEventResponse(SlaEventEntity e) {
        return new SlaDtos.SlaEventResponse(
                e.getId(), e.getEventType(), e.getReason(),
                Times.toInstantUtc(e.getOldDueAt()), Times.toInstantUtc(e.getNewDueAt()),
                e.getOperator(), e.getEventKey(), Times.toInstantUtc(e.getCreatedAt()));
    }
}
