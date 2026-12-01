package com.serviceflow.workorder.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("sf_work_order")
public class WorkOrderEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String workOrderNo;
    private Long serviceRequestId;
    private Long customerId;
    private Long customerProductId;
    private String customerSnapshotJson;
    private String productSnapshotJson;
    private String contactSnapshotJson;
    private String faultCategory;
    private String faultDescription;
    private String priority;
    private String status;
    private String warrantyStatus;
    private String warrantyBasis;
    private Long currentEngineerId;
    private String regionCode;
    private Long parentWorkOrderId;
    private Integer reworkCount;
    private String exceptionFlags;
    private LocalDateTime submittedAt;
    private LocalDateTime firstRespondedAt;
    private LocalDateTime repairCompletedAt;
    private LocalDateTime closedAt;
    private LocalDateTime cancelledAt;
    private String cancelReason;
    private Integer version;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getWorkOrderNo() { return workOrderNo; }
    public void setWorkOrderNo(String workOrderNo) { this.workOrderNo = workOrderNo; }
    public Long getServiceRequestId() { return serviceRequestId; }
    public void setServiceRequestId(Long serviceRequestId) { this.serviceRequestId = serviceRequestId; }
    public Long getCustomerId() { return customerId; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public Long getCustomerProductId() { return customerProductId; }
    public void setCustomerProductId(Long customerProductId) { this.customerProductId = customerProductId; }
    public String getCustomerSnapshotJson() { return customerSnapshotJson; }
    public void setCustomerSnapshotJson(String customerSnapshotJson) { this.customerSnapshotJson = customerSnapshotJson; }
    public String getProductSnapshotJson() { return productSnapshotJson; }
    public void setProductSnapshotJson(String productSnapshotJson) { this.productSnapshotJson = productSnapshotJson; }
    public String getContactSnapshotJson() { return contactSnapshotJson; }
    public void setContactSnapshotJson(String contactSnapshotJson) { this.contactSnapshotJson = contactSnapshotJson; }
    public String getFaultCategory() { return faultCategory; }
    public void setFaultCategory(String faultCategory) { this.faultCategory = faultCategory; }
    public String getFaultDescription() { return faultDescription; }
    public void setFaultDescription(String faultDescription) { this.faultDescription = faultDescription; }
    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getWarrantyStatus() { return warrantyStatus; }
    public void setWarrantyStatus(String warrantyStatus) { this.warrantyStatus = warrantyStatus; }
    public String getWarrantyBasis() { return warrantyBasis; }
    public void setWarrantyBasis(String warrantyBasis) { this.warrantyBasis = warrantyBasis; }
    public Long getCurrentEngineerId() { return currentEngineerId; }
    public void setCurrentEngineerId(Long currentEngineerId) { this.currentEngineerId = currentEngineerId; }
    public String getRegionCode() { return regionCode; }
    public void setRegionCode(String regionCode) { this.regionCode = regionCode; }
    public Long getParentWorkOrderId() { return parentWorkOrderId; }
    public void setParentWorkOrderId(Long parentWorkOrderId) { this.parentWorkOrderId = parentWorkOrderId; }
    public Integer getReworkCount() { return reworkCount; }
    public void setReworkCount(Integer reworkCount) { this.reworkCount = reworkCount; }
    public String getExceptionFlags() { return exceptionFlags; }
    public void setExceptionFlags(String exceptionFlags) { this.exceptionFlags = exceptionFlags; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
    public LocalDateTime getFirstRespondedAt() { return firstRespondedAt; }
    public void setFirstRespondedAt(LocalDateTime firstRespondedAt) { this.firstRespondedAt = firstRespondedAt; }
    public LocalDateTime getRepairCompletedAt() { return repairCompletedAt; }
    public void setRepairCompletedAt(LocalDateTime repairCompletedAt) { this.repairCompletedAt = repairCompletedAt; }
    public LocalDateTime getClosedAt() { return closedAt; }
    public void setClosedAt(LocalDateTime closedAt) { this.closedAt = closedAt; }
    public LocalDateTime getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(LocalDateTime cancelledAt) { this.cancelledAt = cancelledAt; }
    public String getCancelReason() { return cancelReason; }
    public void setCancelReason(String cancelReason) { this.cancelReason = cancelReason; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
