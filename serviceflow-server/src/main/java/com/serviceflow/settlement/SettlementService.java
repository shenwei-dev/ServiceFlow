package com.serviceflow.settlement;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.quote.QuoteService;
import com.serviceflow.quote.entity.QuoteEntity;
import com.serviceflow.repair.WorkOrderLifecycleService;
import com.serviceflow.settlement.entity.SettlementEntity;
import com.serviceflow.settlement.mapper.SettlementMapper;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.util.Times;
import com.serviceflow.workorder.BusinessNumberGenerator;
import com.serviceflow.workorder.WorkOrderStatus;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;


@Service
public class SettlementService {

    private final SettlementMapper settlementMapper;
    private final QuoteService quoteService;
    private final WorkOrderLifecycleService lifecycle;
    private final BusinessNumberGenerator numberGenerator;
    private final DataScopeResolver dataScope;
    private final TransactionTemplate transactionTemplate;

    public SettlementService(SettlementMapper settlementMapper, QuoteService quoteService,
                             WorkOrderLifecycleService lifecycle,
                             BusinessNumberGenerator numberGenerator,
                             DataScopeResolver dataScope,
                             PlatformTransactionManager transactionManager) {
        this.settlementMapper = settlementMapper;
        this.quoteService = quoteService;
        this.lifecycle = lifecycle;
        this.numberGenerator = numberGenerator;
        this.dataScope = dataScope;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public SettlementDtos.SettlementResponse settle(Long workOrderId,
                                                    SettlementDtos.SettlementRequest request) {
        var user = dataScope.current();
        WorkOrderEntity workOrder = lifecycle.requireInScope(workOrderId);
        if (!WorkOrderStatus.COMPLETED.name().equals(workOrder.getStatus())) {
            throw new ServiceFlowException(ErrorCode.SETTLEMENT_NOT_ALLOWED,
                    "只有已完成工单可以结算");
        }
        SettlementEntity existing = findByWorkOrder(workOrderId);
        if (existing != null) {
            return toResponse(existing);
        }
        try {
            return transactionTemplate.execute(status -> doSettle(workOrder, user.username()));
        } catch (DuplicateKeyException ex) {
            SettlementEntity duplicate = findByWorkOrder(workOrderId);
            if (duplicate != null) {
                return toResponse(duplicate);
            }
            throw new ServiceFlowException(ErrorCode.SETTLEMENT_NOT_ALLOWED, "结算并发冲突，请重试");
        }
    }

    public SettlementDtos.SettlementResponse get(Long workOrderId) {
        lifecycle.requireInScope(workOrderId);
        SettlementEntity entity = findByWorkOrder(workOrderId);
        if (entity == null) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "工单还没有结算记录");
        }
        return toResponse(entity);
    }

    private SettlementDtos.SettlementResponse doSettle(WorkOrderEntity workOrder, String operator) {
        QuoteEntity quote = quoteService.effectiveApproved(workOrder.getId());
        BigDecimal receivable = quote == null ? BigDecimal.ZERO : quote.getPayableAmount();
        BigDecimal discount = quote == null ? BigDecimal.ZERO : quote.getDiscountAmount();
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        SettlementEntity entity = new SettlementEntity();
        entity.setSettlementNo(numberGenerator.generate("ST", "SETTLEMENT"));
        entity.setWorkOrderId(workOrder.getId());
        entity.setQuoteId(quote == null ? null : quote.getId());
        entity.setQuoteVersion(quote == null ? null : quote.getVersion());
        entity.setReceivableAmount(receivable);
        entity.setDiscountAmount(discount);
        entity.setReceivedAmount(receivable);
        entity.setSimulatedPaymentNo("SIM-" + entity.getSettlementNo());
        entity.setStatus("COMPLETED");
        entity.setIdempotencyKey("SETTLE:" + workOrder.getId());
        entity.setCreatedAt(now);
        settlementMapper.insert(entity);
        return toResponse(entity);
    }

    private SettlementEntity findByWorkOrder(Long workOrderId) {
        return settlementMapper.selectOne(new LambdaQueryWrapper<SettlementEntity>()
                .eq(SettlementEntity::getWorkOrderId, workOrderId)
                .last("LIMIT 1"));
    }

    private SettlementDtos.SettlementResponse toResponse(SettlementEntity entity) {
        return new SettlementDtos.SettlementResponse(entity.getId(), entity.getSettlementNo(),
                entity.getWorkOrderId(), entity.getQuoteId(), entity.getQuoteVersion(),
                entity.getReceivableAmount(), entity.getDiscountAmount(), entity.getReceivedAmount(),
                entity.getSimulatedPaymentNo(), entity.getStatus(), true,
                Times.toInstantUtc(entity.getCreatedAt()));
    }
}