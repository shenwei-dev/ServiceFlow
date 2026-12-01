package com.serviceflow.settlement;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.exceptioncase.ExceptionCaseEnums;
import com.serviceflow.exceptioncase.entity.ExceptionCaseEntity;
import com.serviceflow.exceptioncase.mapper.ExceptionCaseMapper;
import com.serviceflow.parts.entity.PartReservationEntity;
import com.serviceflow.parts.mapper.PartReservationMapper;
import com.serviceflow.quote.entity.QuoteEntity;
import com.serviceflow.quote.mapper.QuoteMapper;
import com.serviceflow.repair.WorkOrderLifecycleService;
import com.serviceflow.repair.entity.AcceptanceEntity;
import com.serviceflow.repair.entity.RepairRecordEntity;
import com.serviceflow.repair.mapper.AcceptanceMapper;
import com.serviceflow.repair.mapper.RepairRecordMapper;
import com.serviceflow.settlement.entity.SettlementEntity;
import com.serviceflow.settlement.mapper.SettlementMapper;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.workorder.WorkOrderAction;
import com.serviceflow.workorder.WorkOrderStatus;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import com.serviceflow.workflow.entity.BusinessApprovalEntity;
import com.serviceflow.workflow.mapper.BusinessApprovalMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;


@Service
public class CloseService {

    private final WorkOrderLifecycleService lifecycle;
    private final RepairRecordMapper repairRecordMapper;
    private final AcceptanceMapper acceptanceMapper;
    private final PartReservationMapper reservationMapper;
    private final QuoteMapper quoteMapper;
    private final BusinessApprovalMapper approvalMapper;
    private final SettlementMapper settlementMapper;
    private final ExceptionCaseMapper exceptionCaseMapper;
    private final DataScopeResolver dataScope;

    public CloseService(WorkOrderLifecycleService lifecycle,
                        RepairRecordMapper repairRecordMapper,
                        AcceptanceMapper acceptanceMapper,
                        PartReservationMapper reservationMapper,
                        QuoteMapper quoteMapper,
                        BusinessApprovalMapper approvalMapper,
                        SettlementMapper settlementMapper,
                        ExceptionCaseMapper exceptionCaseMapper,
                        DataScopeResolver dataScope) {
        this.lifecycle = lifecycle;
        this.repairRecordMapper = repairRecordMapper;
        this.acceptanceMapper = acceptanceMapper;
        this.reservationMapper = reservationMapper;
        this.quoteMapper = quoteMapper;
        this.approvalMapper = approvalMapper;
        this.settlementMapper = settlementMapper;
        this.exceptionCaseMapper = exceptionCaseMapper;
        this.dataScope = dataScope;
    }

    @Transactional
    public WorkOrderEntity close(Long workOrderId) {
        AuthenticatedUser user = dataScope.current();
        WorkOrderEntity workOrder = lifecycle.requireInScope(workOrderId);
        if (!WorkOrderStatus.COMPLETED.name().equals(workOrder.getStatus())) {
            throw new ServiceFlowException(ErrorCode.CLOSURE_PRECONDITION_FAILED,
                    "只有已完成工单可以关闭");
        }
        requireRepairRecord(workOrderId);
        requireAcceptance(workOrderId);

        long activeReservations = reservationMapper.selectCount(
                new LambdaQueryWrapper<PartReservationEntity>()
                        .eq(PartReservationEntity::getWorkOrderId, workOrderId)
                        .eq(PartReservationEntity::getStatus, "RESERVED"));
        if (activeReservations > 0) {
            throw new ServiceFlowException(ErrorCode.CLOSURE_PRECONDITION_FAILED,
                    "仍有未释放的备件预占，不能关闭");
        }

        List<QuoteEntity> quotes = quoteMapper.selectList(new LambdaQueryWrapper<QuoteEntity>()
                .eq(QuoteEntity::getWorkOrderId, workOrderId));
        if (!quotes.isEmpty()) {
            List<Long> quoteIds = quotes.stream().map(QuoteEntity::getId).toList();
            long pendingApprovals = approvalMapper.selectCount(
                    new LambdaQueryWrapper<BusinessApprovalEntity>()
                            .eq(BusinessApprovalEntity::getBusinessType, "QUOTE")
                            .in(BusinessApprovalEntity::getBusinessId, quoteIds)
                            .eq(BusinessApprovalEntity::getStatus, "PENDING"));
            if (pendingApprovals > 0) {
                throw new ServiceFlowException(ErrorCode.CLOSURE_PRECONDITION_FAILED,
                        "仍有进行中的报价审批，不能关闭");
            }
        }

        QuoteEntity effective = quoteMapper.selectOne(new LambdaQueryWrapper<QuoteEntity>()
                .eq(QuoteEntity::getWorkOrderId, workOrderId)
                .eq(QuoteEntity::getStatus, "APPROVED")
                .eq(QuoteEntity::getEffectiveFlag, true)
                .orderByDesc(QuoteEntity::getVersion)
                .last("LIMIT 1"));
        if (effective != null && effective.getPayableAmount().compareTo(BigDecimal.ZERO) > 0) {
            SettlementEntity settlement = settlementMapper.selectOne(
                    new LambdaQueryWrapper<SettlementEntity>()
                            .eq(SettlementEntity::getWorkOrderId, workOrderId)
                            .last("LIMIT 1"));
            if (settlement == null || !"COMPLETED".equals(settlement.getStatus())) {
                throw new ServiceFlowException(ErrorCode.CLOSURE_PRECONDITION_FAILED,
                        "应付费用尚未结算，不能关闭");
            }
        }

        long blockingExceptions = exceptionCaseMapper.selectCount(
                new LambdaQueryWrapper<ExceptionCaseEntity>()
                        .eq(ExceptionCaseEntity::getWorkOrderId, workOrderId)
                        .eq(ExceptionCaseEntity::getStatus, ExceptionCaseEnums.ExceptionStatus.OPEN.name())
                        .eq(ExceptionCaseEntity::getSeverity, ExceptionCaseEnums.Severity.HIGH.name()));
        if (blockingExceptions > 0) {
            throw new ServiceFlowException(ErrorCode.CLOSURE_PRECONDITION_FAILED,
                    "仍有未处理的高等级异常，不能关闭");
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        lifecycle.transition(workOrder, WorkOrderAction.CLOSE, user, "关闭工单");
        lifecycle.markClosed(workOrderId, now);
        return lifecycle.requireInScope(workOrderId);
    }

    private void requireRepairRecord(Long workOrderId) {
        RepairRecordEntity record = repairRecordMapper.selectOne(
                new LambdaQueryWrapper<RepairRecordEntity>()
                        .eq(RepairRecordEntity::getWorkOrderId, workOrderId)
                        .orderByDesc(RepairRecordEntity::getId)
                        .last("LIMIT 1"));
        if (record == null || blank(record.getCauseCategory()) || blank(record.getCauseNote())
                || blank(record.getRepairAction()) || blank(record.getRepairResult())) {
            throw new ServiceFlowException(ErrorCode.CLOSURE_PRECONDITION_FAILED,
                    "维修记录不完整，不能关闭");
        }
    }

    private void requireAcceptance(Long workOrderId) {
        AcceptanceEntity acceptance = acceptanceMapper.selectOne(
                new LambdaQueryWrapper<AcceptanceEntity>()
                        .eq(AcceptanceEntity::getWorkOrderId, workOrderId)
                        .orderByDesc(AcceptanceEntity::getAttemptNo)
                        .last("LIMIT 1"));
        if (acceptance == null || !"APPROVED".equals(acceptance.getResult())) {
            throw new ServiceFlowException(ErrorCode.CLOSURE_PRECONDITION_FAILED,
                    "没有客户验收通过记录，不能关闭");
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}