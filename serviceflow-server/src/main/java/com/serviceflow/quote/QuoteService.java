package com.serviceflow.quote;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.quote.entity.QuoteEntity;
import com.serviceflow.quote.entity.QuoteItemEntity;
import com.serviceflow.quote.mapper.QuoteItemMapper;
import com.serviceflow.quote.mapper.QuoteMapper;
import com.serviceflow.repair.WorkOrderLifecycleService;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.util.Times;
import com.serviceflow.workflow.ApprovalService;
import com.serviceflow.workorder.WorkOrderAction;
import com.serviceflow.workorder.WorkOrderStatus;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Service
public class QuoteService {

    private final QuoteMapper quoteMapper;
    private final QuoteItemMapper itemMapper;
    private final WorkOrderLifecycleService lifecycle;
    private final ApprovalService approvalService;
    private final DataScopeResolver dataScope;

    public QuoteService(QuoteMapper quoteMapper, QuoteItemMapper itemMapper,
                        WorkOrderLifecycleService lifecycle, ApprovalService approvalService,
                        DataScopeResolver dataScope) {
        this.quoteMapper = quoteMapper;
        this.itemMapper = itemMapper;
        this.lifecycle = lifecycle;
        this.approvalService = approvalService;
        this.dataScope = dataScope;
    }

    @Transactional
    public QuoteDtos.QuoteResponse create(Long workOrderId, QuoteDtos.QuoteRequest request) {
        AuthenticatedUser user = dataScope.current();
        WorkOrderEntity workOrder = lifecycle.requireInScope(workOrderId);
        if (!WorkOrderStatus.DIAGNOSING.name().equals(workOrder.getStatus())) {
            throw new ServiceFlowException(ErrorCode.QUOTE_INVALID_STATE,
                    "只有检查中的工单可以创建报价版本");
        }
        BigDecimal parts = money(request.partsAmount());
        BigDecimal labor = money(request.laborAmount());
        BigDecimal other = money(request.otherAmount());
        BigDecimal discount = money(request.discountAmount());
        BigDecimal total = parts.add(labor).add(other);
        if (discount.compareTo(total) > 0) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED, "减免金额不能超过报价总额");
        }
        boolean inWarranty = "IN_WARRANTY".equals(workOrder.getWarrantyStatus());
        BigDecimal payable = inWarranty ? BigDecimal.ZERO : total.subtract(discount);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        int version = nextVersion(workOrderId);

        QuoteEntity quote = new QuoteEntity();
        quote.setQuoteNo("Q" + workOrder.getWorkOrderNo() + "-V" + version);
        quote.setWorkOrderId(workOrderId);
        quote.setVersion(version);
        quote.setPartsAmount(parts);
        quote.setLaborAmount(labor);
        quote.setOtherAmount(other);
        quote.setTotalAmount(money(total));
        quote.setDiscountAmount(discount);
        quote.setPayableAmount(money(payable));
        quote.setWarrantyStatus(workOrder.getWarrantyStatus());
        quote.setStatus("DRAFT");
        quote.setEffectiveFlag(false);
        quote.setSubmittedBy(user.username());
        quote.setCreatedAt(now);
        quote.setUpdatedAt(now);
        quoteMapper.insert(quote);

        if (request.items() != null) {
            for (QuoteDtos.QuoteItemRequest item : request.items()) {
                QuoteItemEntity entity = new QuoteItemEntity();
                entity.setQuoteId(quote.getId());
                entity.setItemType(item.itemType());
                entity.setSourceRef(item.sourceRef());
                entity.setQuantity(item.quantity());
                entity.setUnitPrice(money(item.unitPrice()));
                entity.setAmount(money(item.unitPrice().multiply(BigDecimal.valueOf(item.quantity()))));
                entity.setDescription(item.description());
                itemMapper.insert(entity);
            }
        }
        return toResponse(quote);
    }

    @Transactional
    public QuoteDtos.QuoteResponse submit(Long quoteId) {
        AuthenticatedUser user = dataScope.current();
        QuoteEntity quote = require(quoteId);
        if ("PENDING_APPROVAL".equals(quote.getStatus()) || "APPROVED".equals(quote.getStatus())) {
            return toResponse(quote);
        }
        if (!"DRAFT".equals(quote.getStatus())) {
            throw new ServiceFlowException(ErrorCode.QUOTE_INVALID_STATE,
                    "只有草稿报价可以提交；已驳回的报价必须创建新版本");
        }
        WorkOrderEntity workOrder = lifecycle.requireInScope(quote.getWorkOrderId());
        if (!WorkOrderStatus.DIAGNOSING.name().equals(workOrder.getStatus())) {
            throw new ServiceFlowException(ErrorCode.QUOTE_INVALID_STATE,
                    "只有检查中的工单可以提交报价审批");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        lifecycle.transition(workOrder, WorkOrderAction.SUBMIT_QUOTE, user,
                "提交报价 V" + quote.getVersion());

        quoteMapper.update(null, new LambdaUpdateWrapper<QuoteEntity>()
                .eq(QuoteEntity::getWorkOrderId, quote.getWorkOrderId())
                .ne(QuoteEntity::getId, quote.getId())
                .set(QuoteEntity::getEffectiveFlag, false)
                .set(QuoteEntity::getUpdatedAt, now));
        quote.setStatus("PENDING_APPROVAL");
        quote.setUpdatedAt(now);
        quoteMapper.updateById(quote);
        approvalService.startQuoteApproval(quote, workOrder, user);
        return toResponse(quote);
    }

    public List<QuoteDtos.QuoteResponse> list(Long workOrderId) {
        lifecycle.requireInScope(workOrderId);
        return quoteMapper.selectList(new LambdaQueryWrapper<QuoteEntity>()
                        .eq(QuoteEntity::getWorkOrderId, workOrderId)
                        .orderByAsc(QuoteEntity::getVersion))
                .stream().map(this::toResponse).toList();
    }

    public QuoteDtos.QuoteResponse get(Long quoteId) {
        QuoteEntity quote = require(quoteId);
        lifecycle.requireInScope(quote.getWorkOrderId());
        return toResponse(quote);
    }

    public QuoteEntity effectiveApproved(Long workOrderId) {
        return quoteMapper.selectOne(new LambdaQueryWrapper<QuoteEntity>()
                .eq(QuoteEntity::getWorkOrderId, workOrderId)
                .eq(QuoteEntity::getStatus, "APPROVED")
                .eq(QuoteEntity::getEffectiveFlag, true)
                .orderByDesc(QuoteEntity::getVersion)
                .last("LIMIT 1"));
    }

    private QuoteEntity require(Long quoteId) {
        QuoteEntity quote = quoteMapper.selectById(quoteId);
        if (quote == null) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "报价不存在");
        }
        return quote;
    }

    private int nextVersion(Long workOrderId) {
        QuoteEntity latest = quoteMapper.selectOne(new LambdaQueryWrapper<QuoteEntity>()
                .eq(QuoteEntity::getWorkOrderId, workOrderId)
                .orderByDesc(QuoteEntity::getVersion)
                .last("LIMIT 1"));
        return latest == null ? 1 : latest.getVersion() + 1;
    }

    private static BigDecimal money(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    private QuoteDtos.QuoteResponse toResponse(QuoteEntity entity) {
        List<QuoteDtos.QuoteItemResponse> items = new ArrayList<>();
        for (QuoteItemEntity item : itemMapper.selectList(new LambdaQueryWrapper<QuoteItemEntity>()
                .eq(QuoteItemEntity::getQuoteId, entity.getId())
                .orderByAsc(QuoteItemEntity::getId))) {
            items.add(new QuoteDtos.QuoteItemResponse(item.getId(), item.getItemType(),
                    item.getSourceRef(), item.getQuantity(), item.getUnitPrice(),
                    item.getAmount(), item.getDescription()));
        }
        return new QuoteDtos.QuoteResponse(entity.getId(), entity.getQuoteNo(),
                entity.getWorkOrderId(), entity.getVersion(), entity.getPartsAmount(),
                entity.getLaborAmount(), entity.getOtherAmount(), entity.getTotalAmount(),
                entity.getDiscountAmount(), entity.getPayableAmount(), entity.getWarrantyStatus(),
                entity.getStatus(), entity.getEffectiveFlag(), entity.getSubmittedBy(),
                Times.toInstantUtc(entity.getCreatedAt()), items);
    }
}