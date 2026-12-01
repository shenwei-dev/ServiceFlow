package com.serviceflow.masterdata.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("sf_part_model_compatibility")
public class PartCompatibilityEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long sparePartId;
    private Long productModelId;
    private Boolean compatible;
    private String note;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getSparePartId() { return sparePartId; }
    public void setSparePartId(Long sparePartId) { this.sparePartId = sparePartId; }
    public Long getProductModelId() { return productModelId; }
    public void setProductModelId(Long productModelId) { this.productModelId = productModelId; }
    public Boolean getCompatible() { return compatible; }
    public void setCompatible(Boolean compatible) { this.compatible = compatible; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
}
