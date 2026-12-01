package com.serviceflow.sla.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("sf_sla_policy")
public class SlaPolicyEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String priority;
    private Integer responseMinutes;
    private Integer resolutionMinutes;
    private Boolean allowPauseOnParts;
    private Boolean allowPauseOnCustomer;
    private Integer maxEscalationLevel;
    private String status;
    private String description;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }
    public Integer getResponseMinutes() { return responseMinutes; }
    public void setResponseMinutes(Integer responseMinutes) { this.responseMinutes = responseMinutes; }
    public Integer getResolutionMinutes() { return resolutionMinutes; }
    public void setResolutionMinutes(Integer resolutionMinutes) { this.resolutionMinutes = resolutionMinutes; }
    public Boolean getAllowPauseOnParts() { return allowPauseOnParts; }
    public void setAllowPauseOnParts(Boolean allowPauseOnParts) { this.allowPauseOnParts = allowPauseOnParts; }
    public Boolean getAllowPauseOnCustomer() { return allowPauseOnCustomer; }
    public void setAllowPauseOnCustomer(Boolean allowPauseOnCustomer) { this.allowPauseOnCustomer = allowPauseOnCustomer; }
    public Integer getMaxEscalationLevel() { return maxEscalationLevel; }
    public void setMaxEscalationLevel(Integer maxEscalationLevel) { this.maxEscalationLevel = maxEscalationLevel; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
