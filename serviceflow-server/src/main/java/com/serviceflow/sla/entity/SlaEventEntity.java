package com.serviceflow.sla.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("sf_sla_event")
public class SlaEventEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long workOrderId;
    private String eventType;
    private String reason;
    private LocalDateTime oldDueAt;
    private LocalDateTime newDueAt;
    private String operator;
    private String eventKey;
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getWorkOrderId() { return workOrderId; }
    public void setWorkOrderId(Long workOrderId) { this.workOrderId = workOrderId; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public LocalDateTime getOldDueAt() { return oldDueAt; }
    public void setOldDueAt(LocalDateTime oldDueAt) { this.oldDueAt = oldDueAt; }
    public LocalDateTime getNewDueAt() { return newDueAt; }
    public void setNewDueAt(LocalDateTime newDueAt) { this.newDueAt = newDueAt; }
    public String getOperator() { return operator; }
    public void setOperator(String operator) { this.operator = operator; }
    public String getEventKey() { return eventKey; }
    public void setEventKey(String eventKey) { this.eventKey = eventKey; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
