package com.serviceflow.repair.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("sf_repair_record")
public class RepairRecordEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long workOrderId;
    private Long engineerId;
    private String diagnosisNote;
    private String causeCategory;
    private String causeNote;
    private String repairAction;
    private String repairResult;
    private Boolean usedParts;
    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
    private String confirmedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getWorkOrderId() { return workOrderId; }
    public void setWorkOrderId(Long workOrderId) { this.workOrderId = workOrderId; }
    public Long getEngineerId() { return engineerId; }
    public void setEngineerId(Long engineerId) { this.engineerId = engineerId; }
    public String getDiagnosisNote() { return diagnosisNote; }
    public void setDiagnosisNote(String diagnosisNote) { this.diagnosisNote = diagnosisNote; }
    public String getCauseCategory() { return causeCategory; }
    public void setCauseCategory(String causeCategory) { this.causeCategory = causeCategory; }
    public String getCauseNote() { return causeNote; }
    public void setCauseNote(String causeNote) { this.causeNote = causeNote; }
    public String getRepairAction() { return repairAction; }
    public void setRepairAction(String repairAction) { this.repairAction = repairAction; }
    public String getRepairResult() { return repairResult; }
    public void setRepairResult(String repairResult) { this.repairResult = repairResult; }
    public Boolean getUsedParts() { return usedParts; }
    public void setUsedParts(Boolean usedParts) { this.usedParts = usedParts; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
    public String getConfirmedBy() { return confirmedBy; }
    public void setConfirmedBy(String confirmedBy) { this.confirmedBy = confirmedBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}