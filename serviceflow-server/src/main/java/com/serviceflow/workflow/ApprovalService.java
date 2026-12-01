package com.serviceflow.workflow;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.quote.entity.QuoteEntity;
import com.serviceflow.quote.mapper.QuoteMapper;
import com.serviceflow.repair.WorkOrderLifecycleService;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.util.Times;
import com.serviceflow.workorder.BusinessNumberGenerator;
import com.serviceflow.workorder.WorkOrderAction;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import com.serviceflow.workflow.entity.ApprovalCallbackEntity;
import com.serviceflow.workflow.entity.ApprovalHistoryEntity;
import com.serviceflow.workflow.entity.ApprovalThresholdEntity;
import com.serviceflow.workflow.entity.BusinessApprovalEntity;
import com.serviceflow.workflow.mapper.ApprovalCallbackMapper;
import com.serviceflow.workflow.mapper.ApprovalHistoryMapper;
import com.serviceflow.workflow.mapper.ApprovalThresholdMapper;
import com.serviceflow.workflow.mapper.BusinessApprovalMapper;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.task.api.Task;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;





@Service
public class ApprovalService {

    public static final String PROCESS_KEY = "repair-quote-approval";

    private final RuntimeService runtimeService;
    private final TaskService taskService;
    private final BusinessApprovalMapper approvalMapper;
    private final ApprovalHistoryMapper historyMapper;
    private final ApprovalCallbackMapper callbackMapper;
    private final ApprovalThresholdMapper thresholdMapper;
    private final QuoteMapper quoteMapper;
    private final WorkOrderLifecycleService lifecycle;
    private final BusinessNumberGenerator numberGenerator;
    private final DataScopeResolver dataScope;
    private final TransactionTemplate transactionTemplate;

    public ApprovalService(RuntimeService runtimeService, TaskService taskService,
                           BusinessApprovalMapper approvalMapper,
                           ApprovalHistoryMapper historyMapper,
                           ApprovalCallbackMapper callbackMapper,
                           ApprovalThresholdMapper thresholdMapper,
                           QuoteMapper quoteMapper,
                           WorkOrderLifecycleService lifecycle,
                           BusinessNumberGenerator numberGenerator,
                           DataScopeResolver dataScope,
                           PlatformTransactionManager transactionManager) {
        this.runtimeService = runtimeService;
        this.taskService = taskService;
        this.approvalMapper = approvalMapper;
        this.historyMapper = historyMapper;
        this.callbackMapper = callbackMapper;
        this.thresholdMapper = thresholdMapper;
        this.quoteMapper = quoteMapper;
        this.lifecycle = lifecycle;
        this.numberGenerator = numberGenerator;
        this.dataScope = dataScope;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public void startQuoteApproval(QuoteEntity quote, WorkOrderEntity workOrder,
                                   AuthenticatedUser user) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        ApprovalThresholdEntity threshold = threshold(quote.getPayableAmount());
        String approvalGroup = threshold == null || threshold.getApproverRole() == null
                ? "SERVICE_MANAGER" : threshold.getApproverRole();
        BusinessApprovalEntity approval = new BusinessApprovalEntity();
        approval.setApprovalNo(numberGenerator.generate("APR", "APPROVAL"));
        approval.setBusinessType("QUOTE");
        approval.setBusinessId(quote.getId());
        approval.setBusinessNo(quote.getQuoteNo());
        approval.setQuoteVersion(quote.getVersion());
        approval.setStatus("PENDING");
        approval.setSubmittedBy(user.username());
        approval.setCreatedAt(now);
        approval.setUpdatedAt(now);

        Map<String, Object> variables = new HashMap<>();
        variables.put("approvalGroup", approvalGroup);
        variables.put("workOrderNo", workOrder.getWorkOrderNo());
        variables.put("quoteVersion", quote.getVersion());
        variables.put("payableAmount", quote.getPayableAmount());
        variables.put("approvalNo", approval.getApprovalNo());
        ProcessInstance instance = runtimeService.startProcessInstanceByKey(
                PROCESS_KEY, quote.getQuoteNo(), variables);
        Task task = taskService.createTaskQuery()
                .processInstanceId(instance.getId()).singleResult();
        if (task == null) {
            throw new ServiceFlowException(ErrorCode.APPROVAL_INVALID_STATE,
                    "报价审批流程未生成待办任务");
        }
        approval.setProcessInstanceId(instance.getId());
        approval.setCurrentTaskId(task.getId());
        approvalMapper.insert(approval);
        history(approval.getId(), "SUBMIT", user.username(), "提交报价 V" + quote.getVersion(),
                quote.getVersion(), now);
    }

    public List<WorkflowDtos.ApprovalTaskResponse> listTasks() {
        List<Task> tasks = taskService.createTaskQuery()
                .taskCandidateGroup("SERVICE_MANAGER")
                .orderByTaskCreateTime().desc()
                .list();
        List<WorkflowDtos.ApprovalTaskResponse> result = new ArrayList<>();
        for (Task task : tasks) {
            BusinessApprovalEntity approval = approvalMapper.selectOne(
                    new LambdaQueryWrapper<BusinessApprovalEntity>()
                            .eq(BusinessApprovalEntity::getCurrentTaskId, task.getId())
                            .last("LIMIT 1"));
            if (approval == null) {
                continue;
            }
            QuoteEntity quote = quoteMapper.selectById(approval.getBusinessId());
            result.add(new WorkflowDtos.ApprovalTaskResponse(
                    task.getId(), approval.getApprovalNo(), approval.getBusinessType(),
                    approval.getBusinessNo(), approval.getQuoteVersion(),
                    quote == null ? BigDecimal.ZERO : quote.getPayableAmount(),
                    approval.getProcessInstanceId(), approval.getStatus(),
                    approval.getSubmittedBy(), task.getCreateTime() == null
                    ? null : task.getCreateTime().toInstant()));
        }
        return result;
    }

    public WorkflowDtos.DecisionResponse decide(String taskId, WorkflowDtos.DecisionRequest request) {
        AuthenticatedUser user = dataScope.current();
        String action = decisionAction(request.action());
        BusinessApprovalEntity approval = approvalMapper.selectOne(
                new LambdaQueryWrapper<BusinessApprovalEntity>()
                        .eq(BusinessApprovalEntity::getCurrentTaskId, taskId)
                        .last("LIMIT 1"));
        if (approval == null) {
            throw new ServiceFlowException(ErrorCode.APPROVAL_NOT_FOUND, "审批任务或业务记录不存在");
        }
        String callbackKey = taskId + ":" + action;
        ApprovalCallbackEntity existing = callbackMapper.selectOne(
                new LambdaQueryWrapper<ApprovalCallbackEntity>()
                        .eq(ApprovalCallbackEntity::getCallbackKey, callbackKey)
                        .last("LIMIT 1"));
        if (existing != null && "DONE".equals(existing.getStatus())) {
            return decisionResponse(approval, taskId, action, user.username(), request.comment(), "DONE");
        }
        if (!"PENDING".equals(approval.getStatus())) {
            throw new ServiceFlowException(ErrorCode.APPROVAL_INVALID_STATE, "审批已处理，不能重复决定");
        }
        Task task = taskService.createTaskQuery().taskId(taskId).singleResult();
        if (task == null) {
            throw new ServiceFlowException(ErrorCode.APPROVAL_INVALID_STATE,
                    "审批任务已结束，请通过回调重试恢复业务状态");
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        ApprovalCallbackEntity callback = existing;
        if (callback == null) {
            callback = new ApprovalCallbackEntity();
            callback.setCallbackKey(callbackKey);
            callback.setApprovalId(approval.getId());
            callback.setTaskId(taskId);
            callback.setAction(action);
            callback.setStatus("PENDING");
            callback.setRetryCount(0);
            callback.setCreatedAt(now);
            callback.setUpdatedAt(now);
            callbackMapper.insert(callback);
        }

        Map<String, Object> variables = new HashMap<>();
        variables.put("approved", "APPROVE".equals(action));
        variables.put("comment", request.comment());
        variables.put("actionBy", user.username());
        taskService.complete(taskId, variables);
        ApprovalCallbackEntity pendingCallback = callback;
        try {
            transactionTemplate.executeWithoutResult(status ->
                    applyBusiness(approval, pendingCallback, action, user, request.comment(), now));
        } catch (RuntimeException ex) {
            pendingCallback.setStatus("FAILED");
            pendingCallback.setLastError(trim(ex.getMessage()));
            pendingCallback.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
            callbackMapper.updateById(pendingCallback);
            throw new ServiceFlowException(ErrorCode.APPROVAL_INVALID_STATE,
                    "审批已通过但业务更新失败，已记录待补偿任务：" + safeMessage(ex));
        }
        return decisionResponse(approval, taskId, action, user.username(), request.comment(), "DONE");
    }

    public WorkflowDtos.CallbackRetryResponse retry(String callbackKey) {
        ApprovalCallbackEntity callback = callbackMapper.selectOne(
                new LambdaQueryWrapper<ApprovalCallbackEntity>()
                        .eq(ApprovalCallbackEntity::getCallbackKey, callbackKey)
                        .last("LIMIT 1"));
        if (callback == null) {
            throw new ServiceFlowException(ErrorCode.APPROVAL_NOT_FOUND, "待补偿回调不存在");
        }
        if ("DONE".equals(callback.getStatus())) {
            return new WorkflowDtos.CallbackRetryResponse(callbackKey, "DONE", "回调已完成，无需重试");
        }
        BusinessApprovalEntity approval = approvalMapper.selectById(callback.getApprovalId());
        if (approval == null) {
            throw new ServiceFlowException(ErrorCode.APPROVAL_NOT_FOUND, "审批记录不存在");
        }
        AuthenticatedUser user = dataScope.current();
        try {
            transactionTemplate.executeWithoutResult(status ->
                    applyBusiness(approval, callback, callback.getAction(), user,
                            approval.getComment(), LocalDateTime.now(ZoneOffset.UTC)));
        } catch (RuntimeException ex) {
            callback.setStatus("FAILED");
            callback.setRetryCount(callback.getRetryCount() + 1);
            callback.setLastError(trim(ex.getMessage()));
            callback.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
            callbackMapper.updateById(callback);
            throw new ServiceFlowException(ErrorCode.APPROVAL_INVALID_STATE,
                    "回调重试仍失败：" + safeMessage(ex));
        }
        return new WorkflowDtos.CallbackRetryResponse(callbackKey, "DONE", "回调已补偿完成");
    }

    public List<WorkflowDtos.ApprovalHistoryResponse> history(String approvalNo) {
        BusinessApprovalEntity approval = approvalMapper.selectOne(
                new LambdaQueryWrapper<BusinessApprovalEntity>()
                        .eq(BusinessApprovalEntity::getApprovalNo, approvalNo)
                        .last("LIMIT 1"));
        if (approval == null) {
            throw new ServiceFlowException(ErrorCode.APPROVAL_NOT_FOUND, "审批记录不存在");
        }
        return historyMapper.selectList(new LambdaQueryWrapper<ApprovalHistoryEntity>()
                        .eq(ApprovalHistoryEntity::getApprovalId, approval.getId())
                        .orderByAsc(ApprovalHistoryEntity::getId))
                .stream().map(item -> new WorkflowDtos.ApprovalHistoryResponse(
                        item.getId(), item.getAction(), item.getActionBy(), item.getComment(),
                        item.getQuoteVersion(), Times.toInstantUtc(item.getCreatedAt())))
                .toList();
    }

    private void applyBusiness(BusinessApprovalEntity approval, ApprovalCallbackEntity callback,
                               String action, AuthenticatedUser user, String comment,
                               LocalDateTime now) {
        QuoteEntity quote = quoteMapper.selectById(approval.getBusinessId());
        if (quote == null) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "报价不存在");
        }
        WorkOrderEntity workOrder = lifecycle.requireInScope(quote.getWorkOrderId());
        if ("APPROVE".equals(action)) {
            quote.setStatus("APPROVED");
            quote.setEffectiveFlag(true);
            quote.setUpdatedAt(now);
            quoteMapper.updateById(quote);
            lifecycle.transition(workOrder, WorkOrderAction.QUOTE_APPROVED, user,
                    comment == null ? "报价审批通过" : comment);
            approval.setStatus("APPROVED");
        } else {
            quote.setStatus("REJECTED");
            quote.setEffectiveFlag(false);
            quote.setUpdatedAt(now);
            quoteMapper.updateById(quote);
            lifecycle.transition(workOrder, WorkOrderAction.QUOTE_REJECTED, user,
                    comment == null ? "报价审批驳回" : comment);
            approval.setStatus("REJECTED");
        }
        approval.setDecidedBy(user.username());
        approval.setComment(comment);
        approval.setUpdatedAt(now);
        approvalMapper.updateById(approval);
        history(approval.getId(), action, user.username(), comment,
                approval.getQuoteVersion(), now);
        callback.setStatus("DONE");
        callback.setUpdatedAt(now);
        callbackMapper.updateById(callback);
    }

    private void history(Long approvalId, String action, String actionBy, String comment,
                         Integer quoteVersion, LocalDateTime now) {
        ApprovalHistoryEntity history = new ApprovalHistoryEntity();
        history.setApprovalId(approvalId);
        history.setAction(action);
        history.setActionBy(actionBy);
        history.setComment(comment);
        history.setQuoteVersion(quoteVersion);
        history.setCreatedAt(now);
        historyMapper.insert(history);
    }

    private ApprovalThresholdEntity threshold(BigDecimal payableAmount) {
        List<ApprovalThresholdEntity> thresholds = thresholdMapper.selectList(
                new LambdaQueryWrapper<ApprovalThresholdEntity>()
                        .eq(ApprovalThresholdEntity::getStatus, "ACTIVE")
                        .orderByAsc(ApprovalThresholdEntity::getMinAmount));
        ApprovalThresholdEntity selected = null;
        for (ApprovalThresholdEntity threshold : thresholds) {
            if (threshold.getMinAmount().compareTo(payableAmount) <= 0) {
                selected = threshold;
            }
        }
        return selected == null && !thresholds.isEmpty() ? thresholds.get(0) : selected;
    }

    private WorkflowDtos.DecisionResponse decisionResponse(BusinessApprovalEntity approval,
                                                           String taskId, String action,
                                                           String decidedBy, String comment,
                                                           String callbackStatus) {
        return new WorkflowDtos.DecisionResponse(approval.getApprovalNo(), taskId,
                "APPROVE".equals(action) ? "APPROVED" : "REJECTED",
                approval.getBusinessNo(), approval.getQuoteVersion(), decidedBy,
                comment, callbackStatus);
    }

    private static String decisionAction(String value) {
        try {
            String action = value.trim().toUpperCase(Locale.ROOT);
            if (!"APPROVE".equals(action) && !"REJECT".equals(action)) {
                throw new IllegalArgumentException();
            }
            return action;
        } catch (RuntimeException ex) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED,
                    "action 只能是 APPROVE 或 REJECT");
        }
    }

    private static String trim(String value) {
        if (value == null) {
            return "unknown";
        }
        return value.length() > 900 ? value.substring(0, 900) : value;
    }

    private static String safeMessage(RuntimeException ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }
}