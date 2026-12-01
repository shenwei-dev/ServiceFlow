package com.serviceflow.repair;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.parts.entity.PartReservationEntity;
import com.serviceflow.parts.mapper.PartReservationMapper;
import com.serviceflow.quote.entity.QuoteEntity;
import com.serviceflow.quote.mapper.QuoteMapper;
import com.serviceflow.repair.entity.AcceptanceEntity;
import com.serviceflow.repair.entity.RepairRecordEntity;
import com.serviceflow.repair.mapper.AcceptanceMapper;
import com.serviceflow.repair.mapper.RepairRecordMapper;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.util.Times;
import com.serviceflow.sla.SlaService;
import com.serviceflow.workorder.WorkOrderAction;
import com.serviceflow.workorder.WorkOrderStatus;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;

@Service
public class RepairService {

    private final RepairRecordMapper repairRecordMapper;
    private final AcceptanceMapper acceptanceMapper;
    private final PartReservationMapper reservationMapper;
    private final QuoteMapper quoteMapper;
    private final WorkOrderLifecycleService lifecycle;
    private final SlaService slaService;
    private final DataScopeResolver dataScope;

    public RepairService(RepairRecordMapper repairRecordMapper,
                         AcceptanceMapper acceptanceMapper,
                         PartReservationMapper reservationMapper,
                         QuoteMapper quoteMapper,
                         WorkOrderLifecycleService lifecycle,
                         SlaService slaService,
                         DataScopeResolver dataScope) {
        this.repairRecordMapper = repairRecordMapper;
        this.acceptanceMapper = acceptanceMapper;
        this.reservationMapper = reservationMapper;
        this.quoteMapper = quoteMapper;
        this.lifecycle = lifecycle;
        this.slaService = slaService;
        this.dataScope = dataScope;
    }

    @Transactional
    public RepairDtos.RepairRecordResponse startDiagnosis(Long workOrderId,
                                                         RepairDtos.DiagnosisRequest request) {
        AuthenticatedUser user = dataScope.current();
        WorkOrderEntity workOrder = lifecycle.requireInScope(workOrderId);
        WorkOrderStatus status = WorkOrderStatus.valueOf(workOrder.getStatus());
        if (status == WorkOrderStatus.ACCEPTED) {
            workOrder = lifecycle.transition(workOrder, WorkOrderAction.START_DIAGNOSIS,
                    user, "开始检查");
        } else if (status != WorkOrderStatus.DIAGNOSING) {
            throw new ServiceFlowException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                    "只有已接单或检查中的工单可以录入检查记录");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        RepairRecordEntity record = latestRecord(workOrderId);
        if (record == null) {
            record = new RepairRecordEntity();
            record.setWorkOrderId(workOrderId);
            record.setEngineerId(workOrder.getCurrentEngineerId());
            record.setDiagnosisNote(request.diagnosisNote());
            record.setUsedParts(false);
            record.setStartedAt(now);
            record.setCreatedAt(now);
            record.setUpdatedAt(now);
            repairRecordMapper.insert(record);
        } else {
            record.setDiagnosisNote(request.diagnosisNote());
            record.setUpdatedAt(now);
            repairRecordMapper.updateById(record);
        }
        return toResponse(record);
    }

    @Transactional
    public RepairDtos.RepairRecordResponse saveRepairRecord(Long workOrderId,
                                                            RepairDtos.RepairRecordRequest request) {
        AuthenticatedUser user = dataScope.current();
        WorkOrderEntity workOrder = lifecycle.requireInScope(workOrderId);
        WorkOrderStatus status = WorkOrderStatus.valueOf(workOrder.getStatus());
        if (status != WorkOrderStatus.DIAGNOSING
                && status != WorkOrderStatus.PENDING_PARTS
                && status != WorkOrderStatus.PENDING_QUOTE_APPROVAL
                && status != WorkOrderStatus.REPAIRING) {
            throw new ServiceFlowException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                    "当前工单状态不允许录入维修记录");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        RepairRecordEntity record = latestRecord(workOrderId);
        if (record == null) {
            record = new RepairRecordEntity();
            record.setWorkOrderId(workOrderId);
            record.setEngineerId(workOrder.getCurrentEngineerId());
            record.setStartedAt(now);
            record.setCreatedAt(now);
        }
        record.setCauseCategory(request.causeCategory());
        record.setCauseNote(request.causeNote());
        record.setRepairAction(request.repairAction());
        record.setRepairResult(request.repairResult());
        record.setUsedParts(Boolean.TRUE.equals(request.usedParts()));
        record.setCompletedAt(now);
        record.setConfirmedBy(user.username());
        record.setUpdatedAt(now);
        if (record.getId() == null) {
            repairRecordMapper.insert(record);
        } else {
            repairRecordMapper.updateById(record);
        }
        return toResponse(record);
    }

    @Transactional
    public WorkOrderEntity startRepair(Long workOrderId) {
        AuthenticatedUser user = dataScope.current();
        WorkOrderEntity workOrder = lifecycle.requireInScope(workOrderId);
        requireApprovedQuoteIfChargeable(workOrder);
        return lifecycle.transition(workOrder, WorkOrderAction.START_REPAIR, user, "开始维修");
    }

    @Transactional
    public WorkOrderEntity submitAcceptance(Long workOrderId) {
        AuthenticatedUser user = dataScope.current();
        WorkOrderEntity workOrder = lifecycle.requireInScope(workOrderId);
        requireApprovedQuoteIfChargeable(workOrder);
        RepairRecordEntity record = latestRecord(workOrderId);
        if (record == null || isBlank(record.getCauseCategory()) || isBlank(record.getCauseNote())
                || isBlank(record.getRepairAction()) || isBlank(record.getRepairResult())) {
            throw new ServiceFlowException(ErrorCode.ACCEPTANCE_INVALID_STATE,
                    "维修记录不完整，不能提交验收");
        }
        long activeReservations = reservationMapper.selectCount(
                new LambdaQueryWrapper<PartReservationEntity>()
                        .eq(PartReservationEntity::getWorkOrderId, workOrderId)
                        .eq(PartReservationEntity::getStatus, "RESERVED"));
        if (activeReservations > 0) {
            throw new ServiceFlowException(ErrorCode.ACCEPTANCE_INVALID_STATE,
                    "仍有未领用或未释放的备件预占，不能提交验收");
        }
        WorkOrderEntity updated = lifecycle.transition(workOrder,
                WorkOrderAction.SUBMIT_ACCEPTANCE, user, "提交验收");
        lifecycle.markRepairCompleted(workOrderId, LocalDateTime.now(ZoneOffset.UTC));
        return updated;
    }

    @Transactional
    public RepairDtos.AcceptanceResponse acceptance(Long workOrderId,
                                                    RepairDtos.AcceptanceRequest request) {
        AuthenticatedUser user = dataScope.current();
        WorkOrderEntity workOrder = lifecycle.requireInScope(workOrderId);
        String result = parseResult(request.result());
        if ("REJECTED".equals(result) && isBlank(request.rejectReason())) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED, "验收驳回必须填写原因");
        }
        if (!WorkOrderStatus.PENDING_ACCEPTANCE.name().equals(workOrder.getStatus())) {
            AcceptanceEntity latest = latestAcceptance(workOrderId);
            if (latest != null && latest.getResult().equals(result)) {
                return toResponse(latest);
            }
            throw new ServiceFlowException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                    "只有待验收工单可以录入验收结果");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        RepairRecordEntity record = latestRecord(workOrderId);
        int attemptNo = latestAttempt(workOrderId) + 1;

        AcceptanceEntity acceptance = new AcceptanceEntity();
        acceptance.setWorkOrderId(workOrderId);
        acceptance.setAttemptNo(attemptNo);
        acceptance.setRepairRecordId(record == null ? null : record.getId());
        acceptance.setResult(result);
        acceptance.setAcceptedBy(user.username());
        acceptance.setCustomerNote(request.customerNote());
        acceptance.setRejectReason(request.rejectReason());
        acceptance.setAcceptedAt(now);
        acceptance.setCreatedAt(now);
        acceptanceMapper.insert(acceptance);

        if ("APPROVED".equals(result)) {
            lifecycle.transition(workOrder, WorkOrderAction.ACCEPTANCE_APPROVED, user,
                    request.customerNote() == null ? "客户验收通过" : request.customerNote());
            slaService.recordResolution(workOrderId, now, user.username());
        } else {
            lifecycle.transition(workOrder, WorkOrderAction.ACCEPTANCE_REJECTED, user,
                    request.rejectReason());
            lifecycle.incrementReworkCount(workOrderId, now);
        }
        return toResponse(acceptance);
    }

    public RepairDtos.RepairRecordResponse record(Long workOrderId) {
        lifecycle.requireInScope(workOrderId);
        RepairRecordEntity record = latestRecord(workOrderId);
        if (record == null) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "工单还没有维修记录");
        }
        return toResponse(record);
    }

    public List<RepairDtos.AcceptanceResponse> acceptances(Long workOrderId) {
        lifecycle.requireInScope(workOrderId);
        return acceptanceMapper.selectList(new LambdaQueryWrapper<AcceptanceEntity>()
                        .eq(AcceptanceEntity::getWorkOrderId, workOrderId)
                        .orderByAsc(AcceptanceEntity::getAttemptNo))
                .stream().map(this::toResponse).toList();
    }

    private void requireApprovedQuoteIfChargeable(WorkOrderEntity workOrder) {
        if ("IN_WARRANTY".equals(workOrder.getWarrantyStatus())) {
            return;
        }
        long approved = quoteMapper.selectCount(new LambdaQueryWrapper<QuoteEntity>()
                .eq(QuoteEntity::getWorkOrderId, workOrder.getId())
                .eq(QuoteEntity::getStatus, "APPROVED")
                .eq(QuoteEntity::getEffectiveFlag, true));
        if (approved == 0) {
            throw new ServiceFlowException(ErrorCode.QUOTE_INVALID_STATE,
                    "收费工单必须先完成报价审批才能开始维修或提交验收");
        }
    }

    private RepairRecordEntity latestRecord(Long workOrderId) {
        return repairRecordMapper.selectOne(new LambdaQueryWrapper<RepairRecordEntity>()
                .eq(RepairRecordEntity::getWorkOrderId, workOrderId)
                .orderByDesc(RepairRecordEntity::getId)
                .last("LIMIT 1"));
    }

    private AcceptanceEntity latestAcceptance(Long workOrderId) {
        return acceptanceMapper.selectOne(new LambdaQueryWrapper<AcceptanceEntity>()
                .eq(AcceptanceEntity::getWorkOrderId, workOrderId)
                .orderByDesc(AcceptanceEntity::getAttemptNo)
                .last("LIMIT 1"));
    }

    private int latestAttempt(Long workOrderId) {
        AcceptanceEntity latest = latestAcceptance(workOrderId);
        return latest == null ? 0 : latest.getAttemptNo();
    }

    private static String parseResult(String value) {
        try {
            String result = value.trim().toUpperCase(Locale.ROOT);
            if (!"APPROVED".equals(result) && !"REJECTED".equals(result)) {
                throw new IllegalArgumentException();
            }
            return result;
        } catch (RuntimeException ex) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED, "result 只能是 APPROVED 或 REJECTED");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private RepairDtos.RepairRecordResponse toResponse(RepairRecordEntity entity) {
        return new RepairDtos.RepairRecordResponse(entity.getId(), entity.getWorkOrderId(),
                entity.getEngineerId(), entity.getDiagnosisNote(), entity.getCauseCategory(),
                entity.getCauseNote(), entity.getRepairAction(), entity.getRepairResult(),
                entity.getUsedParts(), Times.toInstantUtc(entity.getStartedAt()),
                Times.toInstantUtc(entity.getCompletedAt()), entity.getConfirmedBy());
    }

    private RepairDtos.AcceptanceResponse toResponse(AcceptanceEntity entity) {
        return new RepairDtos.AcceptanceResponse(entity.getId(), entity.getWorkOrderId(),
                entity.getAttemptNo(), entity.getRepairRecordId(), entity.getResult(),
                entity.getAcceptedBy(), entity.getCustomerNote(), entity.getRejectReason(),
                Times.toInstantUtc(entity.getAcceptedAt()));
    }
}