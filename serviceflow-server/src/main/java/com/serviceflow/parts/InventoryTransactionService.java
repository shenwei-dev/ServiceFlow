package com.serviceflow.parts;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.serviceflow.masterdata.entity.InventoryEntity;
import com.serviceflow.masterdata.mapper.InventoryMapper;
import com.serviceflow.parts.entity.InventoryMovementEntity;
import com.serviceflow.parts.mapper.InventoryMovementMapper;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;





@Service
public class InventoryTransactionService {

    public static final String TYPE_RESERVE = "RESERVE";
    public static final String TYPE_CONSUME = "CONSUME";
    public static final String TYPE_RELEASE = "RELEASE";
    public static final String TYPE_RETURN = "RETURN";

    private final InventoryMapper inventoryMapper;
    private final InventoryMovementMapper movementMapper;

    public InventoryTransactionService(InventoryMapper inventoryMapper,
                                       InventoryMovementMapper movementMapper) {
        this.inventoryMapper = inventoryMapper;
        this.movementMapper = movementMapper;
    }

    public void reserve(Long workOrderId, Long sparePartId, String warehouseCode, int quantity,
                        String businessNo, String operator, LocalDateTime now) {
        InventoryEntity before = requireInventory(sparePartId, warehouseCode);
        int available = before.getOnHandStock() - before.getReservedStock();
        if (available < quantity) {
            throw new ServiceFlowException(ErrorCode.INSUFFICIENT_STOCK,
                    "可用库存不足：需要 " + quantity + "，可用 " + available);
        }
        int rows = inventoryMapper.update(null, new LambdaUpdateWrapper<InventoryEntity>()
                .eq(InventoryEntity::getId, before.getId())
                .eq(InventoryEntity::getVersion, before.getVersion())
                .apply("on_hand_stock - reserved_stock >= " + quantity)
                .setSql("reserved_stock = reserved_stock + " + quantity + ", version = version + 1"));
        if (rows != 1) {
            throw new ServiceFlowException(ErrorCode.INSUFFICIENT_STOCK,
                    "可用库存不足或发生并发预占冲突，请重试");
        }
        movement(workOrderId, sparePartId, warehouseCode, TYPE_RESERVE, quantity,
                before.getOnHandStock(), before.getOnHandStock(),
                before.getReservedStock(), before.getReservedStock() + quantity,
                businessNo, operator, now);
    }

    public void consume(Long workOrderId, Long sparePartId, String warehouseCode, int quantity,
                        String businessNo, String operator, LocalDateTime now) {
        InventoryEntity before = requireInventory(sparePartId, warehouseCode);
        int rows = inventoryMapper.update(null, new LambdaUpdateWrapper<InventoryEntity>()
                .eq(InventoryEntity::getId, before.getId())
                .eq(InventoryEntity::getVersion, before.getVersion())
                .apply("reserved_stock >= " + quantity + " and on_hand_stock >= " + quantity)
                .setSql("on_hand_stock = on_hand_stock - " + quantity
                        + ", reserved_stock = reserved_stock - " + quantity
                        + ", version = version + 1"));
        if (rows != 1) {
            throw new ServiceFlowException(ErrorCode.PART_NOT_ELIGIBLE,
                    "预占库存不足或已被其他操作处理");
        }
        movement(workOrderId, sparePartId, warehouseCode, TYPE_CONSUME, -quantity,
                before.getOnHandStock(), before.getOnHandStock() - quantity,
                before.getReservedStock(), before.getReservedStock() - quantity,
                businessNo, operator, now);
    }

    public void release(Long workOrderId, Long sparePartId, String warehouseCode, int quantity,
                        String businessNo, String operator, LocalDateTime now) {
        InventoryEntity before = requireInventory(sparePartId, warehouseCode);
        int rows = inventoryMapper.update(null, new LambdaUpdateWrapper<InventoryEntity>()
                .eq(InventoryEntity::getId, before.getId())
                .eq(InventoryEntity::getVersion, before.getVersion())
                .apply("reserved_stock >= " + quantity)
                .setSql("reserved_stock = reserved_stock - " + quantity + ", version = version + 1"));
        if (rows != 1) {
            throw new ServiceFlowException(ErrorCode.PART_NOT_ELIGIBLE,
                    "预占库存不足或已被其他操作处理");
        }
        movement(workOrderId, sparePartId, warehouseCode, TYPE_RELEASE, -quantity,
                before.getOnHandStock(), before.getOnHandStock(),
                before.getReservedStock(), before.getReservedStock() - quantity,
                businessNo, operator, now);
    }

    public void returnPart(Long workOrderId, Long sparePartId, String warehouseCode, int quantity,
                           String businessNo, String operator, LocalDateTime now) {
        InventoryEntity before = requireInventory(sparePartId, warehouseCode);
        int rows = inventoryMapper.update(null, new LambdaUpdateWrapper<InventoryEntity>()
                .eq(InventoryEntity::getId, before.getId())
                .eq(InventoryEntity::getVersion, before.getVersion())
                .setSql("on_hand_stock = on_hand_stock + " + quantity + ", version = version + 1"));
        if (rows != 1) {
            throw new ServiceFlowException(ErrorCode.CONCURRENT_MODIFICATION, "库存发生并发修改，请重试");
        }
        movement(workOrderId, sparePartId, warehouseCode, TYPE_RETURN, quantity,
                before.getOnHandStock(), before.getOnHandStock() + quantity,
                before.getReservedStock(), before.getReservedStock(),
                businessNo, operator, now);
    }

    private InventoryEntity requireInventory(Long sparePartId, String warehouseCode) {
        InventoryEntity entity = inventoryMapper.selectOne(new LambdaQueryWrapper<InventoryEntity>()
                .eq(InventoryEntity::getSparePartId, sparePartId)
                .eq(InventoryEntity::getWarehouseCode, warehouseCode)
                .last("LIMIT 1"));
        if (entity == null) {
            throw new ServiceFlowException(ErrorCode.INSUFFICIENT_STOCK, "备件在该仓库没有库存记录");
        }
        return entity;
    }

    private void movement(Long workOrderId, Long sparePartId, String warehouseCode,
                          String movementType, int quantityDelta,
                          int onHandBefore, int onHandAfter,
                          int reservedBefore, int reservedAfter,
                          String businessNo, String operator, LocalDateTime now) {
        InventoryMovementEntity movement = new InventoryMovementEntity();
        movement.setBusinessNo(businessNo);
        movement.setWorkOrderId(workOrderId);
        movement.setSparePartId(sparePartId);
        movement.setWarehouseCode(warehouseCode);
        movement.setMovementType(movementType);
        movement.setQuantityDelta(quantityDelta);
        movement.setOnHandBefore(onHandBefore);
        movement.setOnHandAfter(onHandAfter);
        movement.setReservedBefore(reservedBefore);
        movement.setReservedAfter(reservedAfter);
        movement.setOperator(operator);
        movement.setCreatedAt(now);
        movementMapper.insert(movement);
    }
}