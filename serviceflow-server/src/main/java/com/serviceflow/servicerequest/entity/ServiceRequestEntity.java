package com.serviceflow.servicerequest.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("sf_service_request")
public class ServiceRequestEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String requestNo;
    private Long customerId;
    private Long customerProductId;
    private String regionCode;
    private String rawDescription;
    private String contactSnapshotJson;
    private String reportedFault;
    private String faultCategory;
    private String source;
    private String prioritySuggested;
    private String priorityConfirmed;
    private String status;
    private String createdBy;
    private String confirmedBy;
    private LocalDateTime submittedAt;
    private LocalDateTime confirmedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getRequestNo() { return requestNo; }
    public void setRequestNo(String requestNo) { this.requestNo = requestNo; }
    public Long getCustomerId() { return customerId; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public Long getCustomerProductId() { return customerProductId; }
    public void setCustomerProductId(Long customerProductId) { this.customerProductId = customerProductId; }
    public String getRegionCode() { return regionCode; }
    public void setRegionCode(String regionCode) { this.regionCode = regionCode; }
    public String getRawDescription() { return rawDescription; }
    public void setRawDescription(String rawDescription) { this.rawDescription = rawDescription; }
    public String getContactSnapshotJson() { return contactSnapshotJson; }
    public void setContactSnapshotJson(String contactSnapshotJson) { this.contactSnapshotJson = contactSnapshotJson; }
    public String getReportedFault() { return reportedFault; }
    public void setReportedFault(String reportedFault) { this.reportedFault = reportedFault; }
    public String getFaultCategory() { return faultCategory; }
    public void setFaultCategory(String faultCategory) { this.faultCategory = faultCategory; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getPrioritySuggested() { return prioritySuggested; }
    public void setPrioritySuggested(String prioritySuggested) { this.prioritySuggested = prioritySuggested; }
    public String getPriorityConfirmed() { return priorityConfirmed; }
    public void setPriorityConfirmed(String priorityConfirmed) { this.priorityConfirmed = priorityConfirmed; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public String getConfirmedBy() { return confirmedBy; }
    public void setConfirmedBy(String confirmedBy) { this.confirmedBy = confirmedBy; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
    public LocalDateTime getConfirmedAt() { return confirmedAt; }
    public void setConfirmedAt(LocalDateTime confirmedAt) { this.confirmedAt = confirmedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
