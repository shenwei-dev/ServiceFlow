package com.serviceflow.parts.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("sf_inventory_movement")
public class InventoryMovementEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String businessNo;
    private Long workOrderId;
    private Long sparePartId;
    private String warehouseCode;
    private String movementType;
    private Integer quantityDelta;
    private Integer onHandBefore;
    private Integer onHandAfter;
    private Integer reservedBefore;
    private Integer reservedAfter;
    private String operator;
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getBusinessNo() { return businessNo; }
    public void setBusinessNo(String businessNo) { this.businessNo = businessNo; }
    public Long getWorkOrderId() { return workOrderId; }
    public void setWorkOrderId(Long workOrderId) { this.workOrderId = workOrderId; }
    public Long getSparePartId() { return sparePartId; }
    public void setSparePartId(Long sparePartId) { this.sparePartId = sparePartId; }
    public String getWarehouseCode() { return warehouseCode; }
    public void setWarehouseCode(String warehouseCode) { this.warehouseCode = warehouseCode; }
    public String getMovementType() { return movementType; }
    public void setMovementType(String movementType) { this.movementType = movementType; }
    public Integer getQuantityDelta() { return quantityDelta; }
    public void setQuantityDelta(Integer quantityDelta) { this.quantityDelta = quantityDelta; }
    public Integer getOnHandBefore() { return onHandBefore; }
    public void setOnHandBefore(Integer onHandBefore) { this.onHandBefore = onHandBefore; }
    public Integer getOnHandAfter() { return onHandAfter; }
    public void setOnHandAfter(Integer onHandAfter) { this.onHandAfter = onHandAfter; }
    public Integer getReservedBefore() { return reservedBefore; }
    public void setReservedBefore(Integer reservedBefore) { this.reservedBefore = reservedBefore; }
    public Integer getReservedAfter() { return reservedAfter; }
    public void setReservedAfter(Integer reservedAfter) { this.reservedAfter = reservedAfter; }
    public String getOperator() { return operator; }
    public void setOperator(String operator) { this.operator = operator; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}