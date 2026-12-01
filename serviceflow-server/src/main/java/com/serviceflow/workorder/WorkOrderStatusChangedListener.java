package com.serviceflow.workorder;

import com.serviceflow.audit.AuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.LinkedHashMap;
import java.util.Map;




@Component
public class WorkOrderStatusChangedListener {

    private static final Logger log = LoggerFactory.getLogger(WorkOrderStatusChangedListener.class);

    private final AuditService auditService;

    public WorkOrderStatusChangedListener(AuditService auditService) {
        this.auditService = auditService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onStatusChanged(WorkOrderStatusChangedEvent event) {
        try {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("workOrderNo", event.workOrderNo());
            params.put("fromStatus", event.fromStatus());
            params.put("toStatus", event.toStatus());
            params.put("reason", event.reason());
            params.put("traceId", event.traceId());
            auditService.record(event.operator(), "WORK_ORDER_" + event.action(),
                    "WORK_ORDER", String.valueOf(event.workOrderId()), "SUCCESS", params);
        } catch (RuntimeException ex) {
            log.warn("状态变更审计写入失败，不影响已提交业务事实: {}", ex.getMessage());
        }
    }
}
