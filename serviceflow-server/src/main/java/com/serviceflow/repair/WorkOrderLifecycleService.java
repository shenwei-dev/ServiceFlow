package com.serviceflow.repair;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.masterdata.entity.EngineerEntity;
import com.serviceflow.masterdata.mapper.EngineerMapper;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.web.TraceContext;
import com.serviceflow.workorder.WorkOrderAction;
import com.serviceflow.workorder.WorkOrderService;
import com.serviceflow.workorder.WorkOrderStateMachine;
import com.serviceflow.workorder.WorkOrderStatus;
import com.serviceflow.workorder.WorkOrderStatusChangedEvent;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import com.serviceflow.workorder.entity.WorkOrderStatusHistoryEntity;
import com.serviceflow.workorder.mapper.WorkOrderMapper;
import com.serviceflow.workorder.mapper.WorkOrderStatusHistoryMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;





@Service
public class WorkOrderLifecycleService {

    private final WorkOrderService workOrderService;
    private final WorkOrderMapper workOrderMapper;
    private final WorkOrderStatusHistoryMapper statusHistoryMapper;
    private final WorkOrderStateMachine stateMachine;
    private final EngineerMapper engineerMapper;
    private final ApplicationEventPublisher eventPublisher;

    public WorkOrderLifecycleService(WorkOrderService workOrderService,
                                     WorkOrderMapper workOrderMapper,
                                     WorkOrderStatusHistoryMapper statusHistoryMapper,
                                     WorkOrderStateMachine stateMachine,
                                     EngineerMapper engineerMapper,
                                     ApplicationEventPublisher eventPublisher) {
        this.workOrderService = workOrderService;
        this.workOrderMapper = workOrderMapper;
        this.statusHistoryMapper = statusHistoryMapper;
        this.stateMachine = stateMachine;
        this.engineerMapper = engineerMapper;
        this.eventPublisher = eventPublisher;
    }

    public WorkOrderEntity requireInScope(Long workOrderId) {
        return workOrderService.requireInScope(workOrderId);
    }

    public WorkOrderEntity transition(Long workOrderId, WorkOrderAction action,
                                      AuthenticatedUser user, String reason) {
        WorkOrderEntity current = workOrderService.requireInScope(workOrderId);
        return transition(current, action, user, reason);
    }

    public WorkOrderEntity transition(WorkOrderEntity current, WorkOrderAction action,
                                      AuthenticatedUser user, String reason) {
        WorkOrderStatus from = WorkOrderStatus.valueOf(current.getStatus());
        WorkOrderStateMachine.TransitionContext context =
                new WorkOrderStateMachine.TransitionContext(
                        user.permissions(), true, null, reason, current.getVersion(),
                        user.userId(), engineerUserId(current.getCurrentEngineerId()),
                        user.isEngineer());
        WorkOrderStatus target = stateMachine.validate(from, action, context);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        String traceId = TraceContext.current();

        int rows = workOrderMapper.update(null, new LambdaUpdateWrapper<WorkOrderEntity>()
                .eq(WorkOrderEntity::getId, current.getId())
                .eq(WorkOrderEntity::getStatus, from.name())
                .eq(WorkOrderEntity::getVersion, current.getVersion())
                .set(WorkOrderEntity::getStatus, target.name())
                .set(WorkOrderEntity::getUpdatedAt, now)
                .setSql("version = version + 1"));
        if (rows != 1) {
            throw new ServiceFlowException(ErrorCode.CONCURRENT_MODIFICATION,
                    "工单状态已被其他操作修改，请刷新后重试");
        }

        WorkOrderStatusHistoryEntity history = new WorkOrderStatusHistoryEntity();
        history.setWorkOrderId(current.getId());
        history.setFromStatus(from.name());
        history.setToStatus(target.name());
        history.setAction(action.name());
        history.setReason(reason);
        history.setOperator(user.username());
        history.setRelatedId(current.getWorkOrderNo());
        history.setTraceId(traceId);
        history.setCreatedAt(now);
        statusHistoryMapper.insert(history);

        eventPublisher.publishEvent(new WorkOrderStatusChangedEvent(
                current.getId(), current.getWorkOrderNo(), from.name(), target.name(),
                action.name(), reason, user.username(), traceId));

        return workOrderMapper.selectById(current.getId());
    }

    public void markRepairCompleted(Long workOrderId, LocalDateTime now) {
        workOrderMapper.update(null, new LambdaUpdateWrapper<WorkOrderEntity>()
                .eq(WorkOrderEntity::getId, workOrderId)
                .set(WorkOrderEntity::getRepairCompletedAt, now)
                .set(WorkOrderEntity::getUpdatedAt, now)
                .setSql("version = version + 1"));
    }

    public void incrementReworkCount(Long workOrderId, LocalDateTime now) {
        workOrderMapper.update(null, new LambdaUpdateWrapper<WorkOrderEntity>()
                .eq(WorkOrderEntity::getId, workOrderId)
                .set(WorkOrderEntity::getUpdatedAt, now)
                .setSql("rework_count = rework_count + 1, version = version + 1"));
    }

    public void markClosed(Long workOrderId, LocalDateTime now) {
        workOrderMapper.update(null, new LambdaUpdateWrapper<WorkOrderEntity>()
                .eq(WorkOrderEntity::getId, workOrderId)
                .set(WorkOrderEntity::getClosedAt, now)
                .set(WorkOrderEntity::getUpdatedAt, now)
                .setSql("version = version + 1"));
    }

    private Long engineerUserId(Long engineerId) {
        if (engineerId == null) {
            return null;
        }
        EngineerEntity engineer = engineerMapper.selectById(engineerId);
        return engineer == null ? null : engineer.getUserId();
    }
}