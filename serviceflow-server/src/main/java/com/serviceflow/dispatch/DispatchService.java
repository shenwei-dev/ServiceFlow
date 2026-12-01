package com.serviceflow.dispatch;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.dispatch.entity.AssignmentEntity;
import com.serviceflow.dispatch.mapper.AssignmentMapper;
import com.serviceflow.exceptioncase.ExceptionCaseEnums;
import com.serviceflow.exceptioncase.entity.ExceptionCaseEntity;
import com.serviceflow.exceptioncase.mapper.ExceptionCaseMapper;
import com.serviceflow.masterdata.entity.EngineerEntity;
import com.serviceflow.masterdata.mapper.EngineerMapper;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.web.TraceContext;
import com.serviceflow.sla.SlaService;
import com.serviceflow.workorder.BusinessNumberGenerator;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Locale;

@Service
public class DispatchService {

    private final WorkOrderMapper workOrderMapper;
    private final WorkOrderStatusHistoryMapper statusHistoryMapper;
    private final AssignmentMapper assignmentMapper;
    private final EngineerMapper engineerMapper;
    private final EngineerCandidateService engineerCandidateService;
    private final ExceptionCaseMapper exceptionCaseMapper;
    private final BusinessNumberGenerator businessNumberGenerator;
    private final SlaService slaService;
    private final WorkOrderService workOrderService;
    private final WorkOrderStateMachine stateMachine;
    private final DataScopeResolver dataScope;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;

    public DispatchService(WorkOrderMapper workOrderMapper,
                           WorkOrderStatusHistoryMapper statusHistoryMapper,
                           AssignmentMapper assignmentMapper,
                           EngineerMapper engineerMapper,
                           EngineerCandidateService engineerCandidateService,
                           ExceptionCaseMapper exceptionCaseMapper,
                           BusinessNumberGenerator businessNumberGenerator,
                           SlaService slaService,
                           WorkOrderService workOrderService,
                           WorkOrderStateMachine stateMachine,
                           DataScopeResolver dataScope,
                           ObjectMapper objectMapper,
                           ApplicationEventPublisher eventPublisher,
                           PlatformTransactionManager transactionManager) {
        this.workOrderMapper = workOrderMapper;
        this.statusHistoryMapper = statusHistoryMapper;
        this.assignmentMapper = assignmentMapper;
        this.engineerMapper = engineerMapper;
        this.engineerCandidateService = engineerCandidateService;
        this.exceptionCaseMapper = exceptionCaseMapper;
        this.businessNumberGenerator = businessNumberGenerator;
        this.slaService = slaService;
        this.workOrderService = workOrderService;
        this.stateMachine = stateMachine;
        this.dataScope = dataScope;
        this.objectMapper = objectMapper;
        this.eventPublisher = eventPublisher;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public List<DispatchDtos.CandidateResponse> candidates(Long workOrderId) {
        WorkOrderEntity workOrder = workOrderService.requireInScope(workOrderId);
        return engineerCandidateService.candidates(workOrder);
    }

    public DispatchDtos.DispatchResult dispatch(Long workOrderId,
                                                DispatchDtos.DispatchRequest request) {
        AuthenticatedUser user = dataScope.current();
        WorkOrderEntity workOrder = workOrderService.requireInScope(workOrderId);
        DispatchEnums.DispatchMode mode = parseMode(request.mode());
        List<DispatchDtos.CandidateResponse> candidates =
                engineerCandidateService.candidates(workOrder);

        if (!WorkOrderStatus.PENDING_ASSIGNMENT.name().equals(workOrder.getStatus())) {
            if (isAssignedTo(workOrder, request.engineerId())) {
                return existingResult(workOrder, candidates);
            }
            throw new ServiceFlowException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                    "只有 PENDING_ASSIGNMENT 工单可以派单，改派请使用 reassign");
        }

        stateMachine.validate(WorkOrderStatus.PENDING_ASSIGNMENT, WorkOrderAction.DISPATCH,
                dispatchContext(user, workOrder.getVersion()));

        if (candidates.isEmpty()) {
            String exceptionNo = createNoCandidateException(workOrder);
            return new DispatchDtos.DispatchResult(false, workOrder.getId(),
                    workOrder.getWorkOrderNo(), workOrder.getStatus(), null, null,
                    exceptionNo, ExceptionCaseEnums.ExceptionType.NO_AVAILABLE_ENGINEER.name(),
                    candidates);
        }

        Long engineerId = chooseEngineer(mode, request.engineerId(), candidates);
        return transactionTemplate.execute(status -> doDispatch(workOrder, candidates,
                engineerId, mode, user));
    }

    private DispatchDtos.DispatchResult doDispatch(WorkOrderEntity original,
                                                   List<DispatchDtos.CandidateResponse> candidates,
                                                   Long engineerId,
                                                   DispatchEnums.DispatchMode mode,
                                                   AuthenticatedUser user) {
        WorkOrderEntity current = workOrderMapper.selectById(original.getId());
        if (current == null) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "工单不存在");
        }
        if (!WorkOrderStatus.PENDING_ASSIGNMENT.name().equals(current.getStatus())) {
            if (isAssignedTo(current, engineerId)) {
                return existingResult(current, candidates);
            }
            throw new ServiceFlowException(ErrorCode.CONCURRENT_MODIFICATION, "工单已被其它派单操作修改");
        }
        WorkOrderStatus target = stateMachine.validate(
                WorkOrderStatus.PENDING_ASSIGNMENT, WorkOrderAction.DISPATCH,
                dispatchContext(user, current.getVersion()));
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        String traceId = TraceContext.current();

        int rows = workOrderMapper.update(null, new LambdaUpdateWrapper<WorkOrderEntity>()
                .eq(WorkOrderEntity::getId, current.getId())
                .eq(WorkOrderEntity::getStatus, WorkOrderStatus.PENDING_ASSIGNMENT.name())
                .eq(WorkOrderEntity::getVersion, current.getVersion())
                .set(WorkOrderEntity::getStatus, target.name())
                .set(WorkOrderEntity::getCurrentEngineerId, engineerId)
                .set(WorkOrderEntity::getUpdatedAt, now)
                .setSql("version = version + 1"));
        if (rows != 1) {
            throw new ServiceFlowException(ErrorCode.CONCURRENT_MODIFICATION, "并发派单冲突");
        }
        incrementEngineerLoad(engineerId);

        var assignment = new AssignmentEntity();
        assignment.setWorkOrderId(current.getId());
        assignment.setEngineerId(engineerId);
        assignment.setDispatchMode(mode.name());
        assignment.setCandidateSnapshotJson(toJson(candidates));
        assignment.setDispatchedBy(user.username());
        assignment.setStatus(DispatchEnums.AssignmentStatus.ASSIGNED.name());
        assignment.setStartedAt(now);
        assignment.setCreatedAt(now);
        assignment.setUpdatedAt(now);
        assignmentMapper.insert(assignment);

        insertHistory(current.getId(), WorkOrderStatus.PENDING_ASSIGNMENT, target,
                WorkOrderAction.DISPATCH, null, user.username(), current.getWorkOrderNo(), traceId, now);
        publish(current.getId(), current.getWorkOrderNo(), WorkOrderStatus.PENDING_ASSIGNMENT,
                target, WorkOrderAction.DISPATCH, null, user.username(), traceId);
        return appliedResult(current.getId(), engineerId, assignment.getId(), candidates);
    }

    public DispatchDtos.DispatchResult accept(Long workOrderId) {
        AuthenticatedUser user = dataScope.current();
        WorkOrderEntity workOrder = workOrderService.requireInScope(workOrderId);
        if (WorkOrderStatus.ACCEPTED.name().equals(workOrder.getStatus())) {
            return existingResult(workOrder, List.of());
        }
        Long engineerUserId = engineerUserId(workOrder.getCurrentEngineerId());
        stateMachine.validate(WorkOrderStatus.ASSIGNED, WorkOrderAction.ACCEPT,
                ownershipContext(user, workOrder.getVersion(), engineerUserId));
        List<DispatchDtos.CandidateResponse> candidates = List.of();
        return transactionTemplate.execute(status -> {
            WorkOrderEntity current = workOrderMapper.selectById(workOrderId);
            if (current == null) {
                throw new ServiceFlowException(ErrorCode.NOT_FOUND, "工单不存在");
            }
            if (WorkOrderStatus.ACCEPTED.name().equals(current.getStatus())) {
                return existingResult(current, candidates);
            }
            WorkOrderStatus target = stateMachine.validate(WorkOrderStatus.ASSIGNED,
                    WorkOrderAction.ACCEPT,
                    ownershipContext(user, current.getVersion(),
                            engineerUserId(current.getCurrentEngineerId())));
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            String traceId = TraceContext.current();
            int rows = workOrderMapper.update(null, new LambdaUpdateWrapper<WorkOrderEntity>()
                    .eq(WorkOrderEntity::getId, workOrderId)
                    .eq(WorkOrderEntity::getStatus, WorkOrderStatus.ASSIGNED.name())
                    .eq(WorkOrderEntity::getVersion, current.getVersion())
                    .set(WorkOrderEntity::getStatus, target.name())
                    .set(WorkOrderEntity::getUpdatedAt, now)
                    .setSql("version = version + 1"));
            if (rows != 1) {
                throw new ServiceFlowException(ErrorCode.CONCURRENT_MODIFICATION, "并发接单冲突");
            }
            Long assignmentId = updateAssignmentStatus(current.getId(), current.getCurrentEngineerId(),
                    DispatchEnums.AssignmentStatus.ACCEPTED.name(), null, now);
            slaService.recordFirstResponse(workOrderId, now, user.username());
            insertHistory(workOrderId, WorkOrderStatus.ASSIGNED, target, WorkOrderAction.ACCEPT,
                    null, user.username(), current.getWorkOrderNo(), traceId, now);
            publish(workOrderId, current.getWorkOrderNo(), WorkOrderStatus.ASSIGNED, target,
                    WorkOrderAction.ACCEPT, null, user.username(), traceId);
            return appliedResult(workOrderId, current.getCurrentEngineerId(), assignmentId, candidates);
        });
    }

    public DispatchDtos.DispatchResult reject(Long workOrderId,
                                              DispatchDtos.RejectRequest request) {
        AuthenticatedUser user = dataScope.current();
        WorkOrderEntity workOrder = workOrderService.requireInScope(workOrderId);
        if (WorkOrderStatus.PENDING_ASSIGNMENT.name().equals(workOrder.getStatus())) {
            return existingResult(workOrder, List.of());
        }
        Long engineerUserId = engineerUserId(workOrder.getCurrentEngineerId());
        stateMachine.validate(WorkOrderStatus.ASSIGNED, WorkOrderAction.REJECT,
                ownershipContext(user, workOrder.getVersion(), engineerUserId));
        return transactionTemplate.execute(status -> {
            WorkOrderEntity current = workOrderMapper.selectById(workOrderId);
            if (current == null) {
                throw new ServiceFlowException(ErrorCode.NOT_FOUND, "工单不存在");
            }
            if (WorkOrderStatus.PENDING_ASSIGNMENT.name().equals(current.getStatus())) {
                return existingResult(current, List.of());
            }
            WorkOrderStatus target = stateMachine.validate(WorkOrderStatus.ASSIGNED,
                    WorkOrderAction.REJECT,
                    ownershipContext(user, current.getVersion(),
                            engineerUserId(current.getCurrentEngineerId())));
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            String traceId = TraceContext.current();
            Long oldEngineerId = current.getCurrentEngineerId();
            int rows = workOrderMapper.update(null, new LambdaUpdateWrapper<WorkOrderEntity>()
                    .eq(WorkOrderEntity::getId, workOrderId)
                    .eq(WorkOrderEntity::getStatus, WorkOrderStatus.ASSIGNED.name())
                    .eq(WorkOrderEntity::getVersion, current.getVersion())
                    .set(WorkOrderEntity::getStatus, target.name())
                    .set(WorkOrderEntity::getUpdatedAt, now)
                    .setSql("current_engineer_id = NULL, version = version + 1"));
            if (rows != 1) {
                throw new ServiceFlowException(ErrorCode.CONCURRENT_MODIFICATION, "并发拒单冲突");
            }
            Long assignmentId = updateAssignmentStatus(workOrderId, oldEngineerId,
                    DispatchEnums.AssignmentStatus.REJECTED.name(), request.reason(), now);
            decrementEngineerLoad(oldEngineerId);
            insertHistory(workOrderId, WorkOrderStatus.ASSIGNED, target, WorkOrderAction.REJECT,
                    request.reason(), user.username(), current.getWorkOrderNo(), traceId, now);
            publish(workOrderId, current.getWorkOrderNo(), WorkOrderStatus.ASSIGNED, target,
                    WorkOrderAction.REJECT, request.reason(), user.username(), traceId);
            return appliedResult(workOrderId, null, assignmentId, List.of());
        });
    }

    public DispatchDtos.DispatchResult reassign(Long workOrderId,
                                                DispatchDtos.ReassignRequest request) {
        AuthenticatedUser user = dataScope.current();
        WorkOrderEntity workOrder = workOrderService.requireInScope(workOrderId);
        List<DispatchDtos.CandidateResponse> candidates =
                engineerCandidateService.candidates(workOrder);
        validateEligible(request.engineerId(), candidates);

        WorkOrderStatus from = WorkOrderStatus.valueOf(workOrder.getStatus());
        if (from != WorkOrderStatus.ASSIGNED && from != WorkOrderStatus.ACCEPTED) {
            throw new ServiceFlowException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                    "只有 ASSIGNED 或 ACCEPTED 工单可以改派");
        }
        if (from == WorkOrderStatus.ASSIGNED
                && request.engineerId().equals(workOrder.getCurrentEngineerId())) {
            return existingResult(workOrder, candidates);
        }
        stateMachine.validate(from, WorkOrderAction.REASSIGN,
                dispatchContext(user, workOrder.getVersion()));
        return transactionTemplate.execute(status -> {
            WorkOrderEntity current = workOrderMapper.selectById(workOrderId);
            if (current == null) {
                throw new ServiceFlowException(ErrorCode.NOT_FOUND, "工单不存在");
            }
            WorkOrderStatus currentFrom = WorkOrderStatus.valueOf(current.getStatus());
            WorkOrderStatus target = stateMachine.validate(currentFrom, WorkOrderAction.REASSIGN,
                    dispatchContext(user, current.getVersion()));
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            String traceId = TraceContext.current();
            Long oldEngineerId = current.getCurrentEngineerId();

            int rows = workOrderMapper.update(null, new LambdaUpdateWrapper<WorkOrderEntity>()
                    .eq(WorkOrderEntity::getId, workOrderId)
                    .in(WorkOrderEntity::getStatus,
                            List.of(WorkOrderStatus.ASSIGNED.name(), WorkOrderStatus.ACCEPTED.name()))
                    .eq(WorkOrderEntity::getVersion, current.getVersion())
                    .set(WorkOrderEntity::getStatus, target.name())
                    .set(WorkOrderEntity::getCurrentEngineerId, request.engineerId())
                    .set(WorkOrderEntity::getUpdatedAt, now)
                    .setSql("version = version + 1"));
            if (rows != 1) {
                throw new ServiceFlowException(ErrorCode.CONCURRENT_MODIFICATION, "并发改派冲突");
            }
            if (oldEngineerId != null) {
                closeAssignment(workOrderId, oldEngineerId, now);
                decrementEngineerLoad(oldEngineerId);
            }
            incrementEngineerLoad(request.engineerId());

            var assignment = new AssignmentEntity();
            assignment.setWorkOrderId(workOrderId);
            assignment.setEngineerId(request.engineerId());
            assignment.setDispatchMode(DispatchEnums.DispatchMode.MANUAL.name());
            assignment.setCandidateSnapshotJson(toJson(candidates));
            assignment.setDispatchedBy(user.username());
            assignment.setStatus(DispatchEnums.AssignmentStatus.ASSIGNED.name());
            assignment.setStartedAt(now);
            assignment.setCreatedAt(now);
            assignment.setUpdatedAt(now);
            assignmentMapper.insert(assignment);

            insertHistory(workOrderId, currentFrom, target, WorkOrderAction.REASSIGN,
                    request.reason(), user.username(), current.getWorkOrderNo(), traceId, now);
            publish(workOrderId, current.getWorkOrderNo(), currentFrom, target,
                    WorkOrderAction.REASSIGN, request.reason(), user.username(), traceId);
            return appliedResult(workOrderId, request.engineerId(), assignment.getId(), candidates);
        });
    }

    private Long chooseEngineer(DispatchEnums.DispatchMode mode, Long requestedEngineerId,
                                List<DispatchDtos.CandidateResponse> candidates) {
        if (mode == DispatchEnums.DispatchMode.AUTO) {
            return candidates.get(0).engineerId();
        }
        if (requestedEngineerId == null) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED, "人工派单必须指定 engineerId");
        }
        validateEligible(requestedEngineerId, candidates);
        return requestedEngineerId;
    }

    private void validateEligible(Long engineerId,
                                  List<DispatchDtos.CandidateResponse> candidates) {
        boolean eligible = candidates.stream()
                .anyMatch(candidate -> candidate.engineerId().equals(engineerId));
        if (!eligible) {
            throw new ServiceFlowException(ErrorCode.ENGINEER_NOT_ELIGIBLE,
                    "工程师不满足技能、区域、在职或最大负载条件，不能派单");
        }
    }

    private void incrementEngineerLoad(Long engineerId) {
        int rows = engineerMapper.update(null, new LambdaUpdateWrapper<EngineerEntity>()
                .eq(EngineerEntity::getId, engineerId)
                .eq(EngineerEntity::getEmploymentStatus, "ACTIVE")
                .eq(EngineerEntity::getAcceptingOrders, true)
                .apply("active_order_count < max_active_orders")
                .setSql("active_order_count = active_order_count + 1"));
        if (rows != 1) {
            throw new ServiceFlowException(ErrorCode.ENGINEER_NOT_ELIGIBLE,
                    "工程师负载已满或状态已变化，派单事务回滚");
        }
    }

    private void decrementEngineerLoad(Long engineerId) {
        if (engineerId == null) {
            return;
        }
        engineerMapper.update(null, new LambdaUpdateWrapper<EngineerEntity>()
                .eq(EngineerEntity::getId, engineerId)
                .apply("active_order_count > 0")
                .setSql("active_order_count = active_order_count - 1"));
    }

    private Long updateAssignmentStatus(Long workOrderId, Long engineerId, String status,
                                        String rejectReason, LocalDateTime now) {
        var assignment = activeAssignment(workOrderId, engineerId);
        if (assignment == null) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "没有进行中的派单记录");
        }
        assignment.setStatus(status);
        if (rejectReason != null) {
            assignment.setRejectReason(rejectReason);
            assignment.setEndedAt(now);
        }
        assignment.setUpdatedAt(now);
        assignmentMapper.updateById(assignment);
        return assignment.getId();
    }

    private void closeAssignment(Long workOrderId, Long engineerId, LocalDateTime now) {
        var assignment = activeAssignment(workOrderId, engineerId);
        if (assignment != null) {
            assignment.setStatus(DispatchEnums.AssignmentStatus.REASSIGNED.name());
            assignment.setEndedAt(now);
            assignment.setUpdatedAt(now);
            assignmentMapper.updateById(assignment);
        }
    }

    private AssignmentEntity activeAssignment(Long workOrderId,
                                                                             Long engineerId) {
        if (engineerId == null) {
            return null;
        }
        return assignmentMapper.selectOne(
                new LambdaQueryWrapper<AssignmentEntity>()
                        .eq(AssignmentEntity::getWorkOrderId, workOrderId)
                        .eq(AssignmentEntity::getEngineerId, engineerId)
                        .in(AssignmentEntity::getStatus,
                                List.of(DispatchEnums.AssignmentStatus.ASSIGNED.name(),
                                        DispatchEnums.AssignmentStatus.ACCEPTED.name()))
                        .orderByDesc(AssignmentEntity::getId)
                        .last("LIMIT 1"));
    }

    private String createNoCandidateException(WorkOrderEntity workOrder) {
        var existing = exceptionCaseMapper.selectOne(new LambdaQueryWrapper<ExceptionCaseEntity>()
                .eq(ExceptionCaseEntity::getWorkOrderId, workOrder.getId())
                .eq(ExceptionCaseEntity::getExceptionType,
                        ExceptionCaseEnums.ExceptionType.NO_AVAILABLE_ENGINEER.name())
                .eq(ExceptionCaseEntity::getStatus, ExceptionCaseEnums.ExceptionStatus.OPEN.name())
                .last("LIMIT 1"));
        if (existing != null) {
            return existing.getExceptionNo();
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        var entity = new ExceptionCaseEntity();
        entity.setExceptionNo(businessNumberGenerator.generate("EXC", "EXCEPTION_CASE"));
        entity.setWorkOrderId(workOrder.getId());
        entity.setExceptionType(ExceptionCaseEnums.ExceptionType.NO_AVAILABLE_ENGINEER.name());
        entity.setTriggerReason("区域 " + workOrder.getRegionCode() + " 内无满足技能、在职与负载条件的候选工程师");
        entity.setStatus(ExceptionCaseEnums.ExceptionStatus.OPEN.name());
        entity.setSeverity(ExceptionCaseEnums.Severity.MEDIUM.name());
        entity.setContextJson(toJson(Map.of(
                "regionCode", workOrder.getRegionCode(),
                "faultCategory", workOrder.getFaultCategory(),
                "priority", workOrder.getPriority())));
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        exceptionCaseMapper.insert(entity);
        return entity.getExceptionNo();
    }

    private void insertHistory(Long workOrderId, WorkOrderStatus from, WorkOrderStatus to,
                               WorkOrderAction action, String reason, String operator,
                               String relatedId, String traceId, LocalDateTime now) {
        var history = new WorkOrderStatusHistoryEntity();
        history.setWorkOrderId(workOrderId);
        history.setFromStatus(from == null ? null : from.name());
        history.setToStatus(to.name());
        history.setAction(action.name());
        history.setReason(reason);
        history.setOperator(operator);
        history.setRelatedId(relatedId);
        history.setTraceId(traceId);
        history.setCreatedAt(now);
        statusHistoryMapper.insert(history);
    }

    private void publish(Long workOrderId, String workOrderNo, WorkOrderStatus from,
                         WorkOrderStatus to, WorkOrderAction action, String reason,
                         String operator, String traceId) {
        eventPublisher.publishEvent(new WorkOrderStatusChangedEvent(
                workOrderId, workOrderNo, from.name(), to.name(), action.name(),
                reason, operator, traceId));
    }

    private DispatchDtos.DispatchResult appliedResult(Long workOrderId, Long engineerId,
                                                      Long assignmentId,
                                                      List<DispatchDtos.CandidateResponse> candidates) {
        WorkOrderEntity current = workOrderMapper.selectById(workOrderId);
        return new DispatchDtos.DispatchResult(true, workOrderId, current.getWorkOrderNo(),
                current.getStatus(), assignmentId, engineerId, null, null, candidates);
    }

    private DispatchDtos.DispatchResult existingResult(
            WorkOrderEntity workOrder, List<DispatchDtos.CandidateResponse> candidates) {
        Long assignmentId = null;
        var assignment = activeAssignment(workOrder.getId(), workOrder.getCurrentEngineerId());
        if (assignment != null) {
            assignmentId = assignment.getId();
        }
        return new DispatchDtos.DispatchResult(true, workOrder.getId(), workOrder.getWorkOrderNo(),
                workOrder.getStatus(), assignmentId, workOrder.getCurrentEngineerId(),
                null, null, candidates);
    }

    private Long engineerUserId(Long engineerId) {
        if (engineerId == null) {
            return null;
        }
        EngineerEntity engineer = engineerMapper.selectById(engineerId);
        return engineer == null ? null : engineer.getUserId();
    }

    private WorkOrderStateMachine.TransitionContext dispatchContext(AuthenticatedUser user,
                                                                   Integer version) {
        return new WorkOrderStateMachine.TransitionContext(
                user.permissions(), true, null, null, version,
                user.userId(), null, false);
    }

    private WorkOrderStateMachine.TransitionContext ownershipContext(AuthenticatedUser user,
                                                                    Integer version,
                                                                    Long currentEngineerUserId) {
        return new WorkOrderStateMachine.TransitionContext(
                user.permissions(), true, null, null, version,
                user.userId(), currentEngineerUserId, true);
    }

    private static boolean isAssignedTo(WorkOrderEntity workOrder, Long engineerId) {
        return engineerId != null && engineerId.equals(workOrder.getCurrentEngineerId())
                && (WorkOrderStatus.ASSIGNED.name().equals(workOrder.getStatus())
                || WorkOrderStatus.ACCEPTED.name().equals(workOrder.getStatus()));
    }

    private static DispatchEnums.DispatchMode parseMode(String mode) {
        try {
            return DispatchEnums.DispatchMode.valueOf(mode.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException ex) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED, "mode 取值不合法");
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new ServiceFlowException(ErrorCode.INTERNAL_ERROR, "候选快照序列化失败");
        }
    }
}
