package com.serviceflow.parts;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.serviceflow.parts.entity.PartReservationEntity;
import com.serviceflow.parts.mapper.PartReservationMapper;
import com.serviceflow.quote.entity.QuoteEntity;
import com.serviceflow.quote.mapper.QuoteMapper;
import com.serviceflow.settlement.entity.SettlementEntity;
import com.serviceflow.settlement.mapper.SettlementMapper;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import com.serviceflow.workflow.entity.BusinessApprovalEntity;
import com.serviceflow.workflow.mapper.BusinessApprovalMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;


@Service
public class CancelPreconditionService {

    private final PartReservationMapper reservationMapper;
    private final InventoryTransactionService inventory;
    private final QuoteMapper quoteMapper;
    private final BusinessApprovalMapper approvalMapper;
    private final SettlementMapper settlementMapper;

    public CancelPreconditionService(PartReservationMapper reservationMapper,
                                     InventoryTransactionService inventory,
                                     QuoteMapper quoteMapper,
                                     BusinessApprovalMapper approvalMapper,
                                     SettlementMapper settlementMapper) {
        this.reservationMapper = reservationMapper;
        this.inventory = inventory;
        this.quoteMapper = quoteMapper;
        this.approvalMapper = approvalMapper;
        this.settlementMapper = settlementMapper;
    }

    public void checkAndRelease(WorkOrderEntity workOrder, String operator) {
        Long settled = settlementMapper.selectCount(new LambdaQueryWrapper<SettlementEntity>()
                .eq(SettlementEntity::getWorkOrderId, workOrder.getId()));
        if (settled != null && settled > 0) {
            throw new ServiceFlowException(ErrorCode.CLOSURE_PRECONDITION_FAILED,
                    "已结算工单不能直接取消");
        }

        List<QuoteEntity> quotes = quoteMapper.selectList(new LambdaQueryWrapper<QuoteEntity>()
                .eq(QuoteEntity::getWorkOrderId, workOrder.getId()));
        if (!quotes.isEmpty()) {
            List<Long> quoteIds = quotes.stream().map(QuoteEntity::getId).toList();
            Long pending = approvalMapper.selectCount(new LambdaQueryWrapper<BusinessApprovalEntity>()
                    .eq(BusinessApprovalEntity::getBusinessType, "QUOTE")
                    .in(BusinessApprovalEntity::getBusinessId, quoteIds)
                    .eq(BusinessApprovalEntity::getStatus, "PENDING"));
            if (pending != null && pending > 0) {
                throw new ServiceFlowException(ErrorCode.CLOSURE_PRECONDITION_FAILED,
                        "仍有进行中的报价审批，不能取消；请先完成审批");
            }
        }

        List<PartReservationEntity> reservations = reservationMapper.selectList(
                new LambdaQueryWrapper<PartReservationEntity>()
                        .eq(PartReservationEntity::getWorkOrderId, workOrder.getId()));
        boolean consumed = reservations.stream().anyMatch(item -> "CONSUMED".equals(item.getStatus()));
        if (consumed) {
            throw new ServiceFlowException(ErrorCode.CLOSURE_PRECONDITION_FAILED,
                    "已领用备件必须先生成归还或完成核销，不能直接取消");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        for (PartReservationEntity reservation : reservations) {
            if (!"RESERVED".equals(reservation.getStatus())) {
                continue;
            }
            inventory.release(workOrder.getId(), reservation.getSparePartId(),
                    reservation.getWarehouseCode(), reservation.getQuantity(),
                    reservation.getRequestNo(), operator, now);
            reservation.setStatus("RELEASED");
            reservation.setUpdatedAt(now);
            reservationMapper.updateById(reservation);
        }
    }
}