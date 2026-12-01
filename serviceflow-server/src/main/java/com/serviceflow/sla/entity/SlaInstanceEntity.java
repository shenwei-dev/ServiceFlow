package com.serviceflow.sla.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("sf_sla_instance")
public class SlaInstanceEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long workOrderId;
    private String priority;
    private LocalDateTime responseDueAt;
    private LocalDateTime resolutionDueAt;
    private LocalDateTime firstRespondedAt;
    private LocalDateTime resolvedAt;
    private String responseStatus;
    private String resolutionStatus;
    private Long pausedDurationSeconds;
    private LocalDateTime pauseStartedAt;
    private String pauseReason;
    private String pauseType;
    private Integer lastEscalationLevel;
    private LocalDateTime lastNotifiedAt;
    private Integer version;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getWorkOrderId() { return workOrderId; }
    public void setWorkOrderId(Long workOrderId) { this.workOrderId = workOrderId; }
    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }
    public LocalDateTime getResponseDueAt() { return responseDueAt; }
    public void setResponseDueAt(LocalDateTime responseDueAt) { this.responseDueAt = responseDueAt; }
    public LocalDateTime getResolutionDueAt() { return resolutionDueAt; }
    public void setResolutionDueAt(LocalDateTime resolutionDueAt) { this.resolutionDueAt = resolutionDueAt; }
    public LocalDateTime getFirstRespondedAt() { return firstRespondedAt; }
    public void setFirstRespondedAt(LocalDateTime firstRespondedAt) { this.firstRespondedAt = firstRespondedAt; }
    public LocalDateTime getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(LocalDateTime resolvedAt) { this.resolvedAt = resolvedAt; }
    public String getResponseStatus() { return responseStatus; }
    public void setResponseStatus(String responseStatus) { this.responseStatus = responseStatus; }
    public String getResolutionStatus() { return resolutionStatus; }
    public void setResolutionStatus(String resolutionStatus) { this.resolutionStatus = resolutionStatus; }
    public Long getPausedDurationSeconds() { return pausedDurationSeconds; }
    public void setPausedDurationSeconds(Long pausedDurationSeconds) { this.pausedDurationSeconds = pausedDurationSeconds; }
    public LocalDateTime getPauseStartedAt() { return pauseStartedAt; }
    public void setPauseStartedAt(LocalDateTime pauseStartedAt) { this.pauseStartedAt = pauseStartedAt; }
    public String getPauseReason() { return pauseReason; }
    public void setPauseReason(String pauseReason) { this.pauseReason = pauseReason; }
    public String getPauseType() { return pauseType; }
    public void setPauseType(String pauseType) { this.pauseType = pauseType; }
    public Integer getLastEscalationLevel() { return lastEscalationLevel; }
    public void setLastEscalationLevel(Integer lastEscalationLevel) { this.lastEscalationLevel = lastEscalationLevel; }
    public LocalDateTime getLastNotifiedAt() { return lastNotifiedAt; }
    public void setLastNotifiedAt(LocalDateTime lastNotifiedAt) { this.lastNotifiedAt = lastNotifiedAt; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
