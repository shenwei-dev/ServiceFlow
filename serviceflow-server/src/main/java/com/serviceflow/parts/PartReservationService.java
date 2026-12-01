package com.serviceflow.parts;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.exceptioncase.ExceptionCaseEnums;
import com.serviceflow.exceptioncase.entity.ExceptionCaseEntity;
import com.serviceflow.exceptioncase.mapper.ExceptionCaseMapper;
import com.serviceflow.masterdata.entity.PartCompatibilityEntity;
import com.serviceflow.masterdata.entity.SparePartEntity;
import com.serviceflow.masterdata.mapper.PartCompatibilityMapper;
import com.serviceflow.masterdata.mapper.SparePartMapper;
import com.serviceflow.parts.entity.InventoryMovementEntity;
import com.serviceflow.parts.entity.PartReservationEntity;
import com.serviceflow.parts.mapper.InventoryMovementMapper;
import com.serviceflow.parts.mapper.PartReservationMapper;
import com.serviceflow.repair.WorkOrderLifecycleService;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.util.Times;
import com.serviceflow.workorder.BusinessNumberGenerator;
import com.serviceflow.workorder.WorkOrderAction;
import com.serviceflow.workorder.WorkOrderStatus;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import com.serviceflow.workorder.mapper.WorkOrderMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

@Service
public class PartReservationService {

    private final PartReservationMapper reservationMapper;
    private final InventoryMovementMapper movementMapper;
    private final SparePartMapper sparePartMapper;
    private final PartCompatibilityMapper compatibilityMapper;
    private final WorkOrderMapper workOrderMapper;
    private final ExceptionCaseMapper exceptionCaseMapper;
    private final WorkOrderLifecycleService lifecycle;
    private final InventoryTransactionService inventory;
    private final BusinessNumberGenerator numberGenerator;
    private final DataScopeResolver dataScope;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public PartReservationService(PartReservationMapper reservationMapper,
                                  InventoryMovementMapper movementMapper,
                                  SparePartMapper sparePartMapper,
                                  PartCompatibilityMapper compatibilityMapper,
                                  WorkOrderMapper workOrderMapper,
                                  ExceptionCaseMapper exceptionCaseMapper,
                                  WorkOrderLifecycleService lifecycle,
                                  InventoryTransactionService inventory,
                                  BusinessNumberGenerator numberGenerator,
                                  DataScopeResolver dataScope,
                                  ObjectMapper objectMapper,
                                  PlatformTransactionManager transactionManager) {
        this.reservationMapper = reservationMapper;
        this.movementMapper = movementMapper;
        this.sparePartMapper = sparePartMapper;
        this.compatibilityMapper = compatibilityMapper;
        this.workOrderMapper = workOrderMapper;
        this.exceptionCaseMapper = exceptionCaseMapper;
        this.lifecycle = lifecycle;
        this.inventory = inventory;
        this.numberGenerator = numberGenerator;
        this.dataScope = dataScope;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public PartDtos.ReservationResponse create(Long workOrderId, PartDtos.ReserveRequest request) {
        AuthenticatedUser user = dataScope.current();
        WorkOrderEntity workOrder = lifecycle.requireInScope(workOrderId);
        PartReservationEntity existing = findByRequestNo(request.requestNo());
        if (existing != null) {
            if (!existing.getWorkOrderId().equals(workOrderId)) {
                throw new ServiceFlowException(ErrorCode.CONFLICT, "requestNo 已用于其他工单");
            }
            return toResponse(existing);
        }
        validatePart(workOrder, request);
        try {
            return transactionTemplate.execute(status -> doCreate(workOrder, request, user));
        } catch (ServiceFlowException ex) {
            if (ex.errorCode() == ErrorCode.INSUFFICIENT_STOCK) {
                recordShortage(workOrder, request, user);
            }
            throw ex;
        } catch (DuplicateKeyException ex) {
            PartReservationEntity duplicate = findByRequestNo(request.requestNo());
            if (duplicate != null && duplicate.getWorkOrderId().equals(workOrderId)) {
                return toResponse(duplicate);
            }
            throw new ServiceFlowException(ErrorCode.CONFLICT, "备件申请单号冲突");
        }
    }

    private PartDtos.ReservationResponse doCreate(WorkOrderEntity workOrder,
                                                  PartDtos.ReserveRequest request,
                                                  AuthenticatedUser user) {
        WorkOrderStatus status = WorkOrderStatus.valueOf(workOrder.getStatus());
        if (status == WorkOrderStatus.DIAGNOSING) {
            workOrder = lifecycle.transition(workOrder, WorkOrderAction.REQUEST_PARTS, user,
                    "申请备件 " + request.requestNo());
        } else if (status != WorkOrderStatus.PENDING_PARTS) {
            throw new ServiceFlowException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                    "只有检查中或待备件工单可以申请备件");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        inventory.reserve(workOrder.getId(), request.sparePartId(), request.warehouseCode(),
                request.quantity(), request.requestNo(), user.username(), now);

        PartReservationEntity entity = new PartReservationEntity();
        entity.setRequestNo(request.requestNo());
        entity.setIdempotencyKey("PART:" + request.requestNo());
        entity.setWorkOrderId(workOrder.getId());
        entity.setSparePartId(request.sparePartId());
        entity.setWarehouseCode(request.warehouseCode());
        entity.setQuantity(request.quantity());
        entity.setStatus("RESERVED");
        entity.setReason(request.reason());
        entity.setExpiresAt(now.plusHours(24));
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        reservationMapper.insert(entity);
        return toResponse(entity);
    }

    @Transactional
    public PartDtos.ReservationResponse consume(Long reservationId, String reason) {
        AuthenticatedUser user = dataScope.current();
        PartReservationEntity entity = requireReservation(reservationId);
        if ("CONSUMED".equals(entity.getStatus())) {
            return toResponse(entity);
        }
        if (!"RESERVED".equals(entity.getStatus())) {
            throw new ServiceFlowException(ErrorCode.PART_NOT_ELIGIBLE, "只有 RESERVED 备件可以领用");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        inventory.consume(entity.getWorkOrderId(), entity.getSparePartId(), entity.getWarehouseCode(),
                entity.getQuantity(), entity.getRequestNo(), user.username(), now);
        entity.setStatus("CONSUMED");
        entity.setUpdatedAt(now);
        reservationMapper.updateById(entity);

        WorkOrderEntity workOrder = workOrderMapper.selectById(entity.getWorkOrderId());
        if (workOrder != null && WorkOrderStatus.PENDING_PARTS.name().equals(workOrder.getStatus())) {
            lifecycle.transition(workOrder, WorkOrderAction.PARTS_READY, user,
                    reason == null ? "备件已领用" : reason);
        }
        return toResponse(entity);
    }

    @Transactional
    public PartDtos.ReservationResponse release(Long reservationId, String reason) {
        AuthenticatedUser user = dataScope.current();
        PartReservationEntity entity = requireReservation(reservationId);
        if ("RELEASED".equals(entity.getStatus())) {
            return toResponse(entity);
        }
        if (!"RESERVED".equals(entity.getStatus())) {
            throw new ServiceFlowException(ErrorCode.PART_NOT_ELIGIBLE, "只有 RESERVED 备件可以释放");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        inventory.release(entity.getWorkOrderId(), entity.getSparePartId(), entity.getWarehouseCode(),
                entity.getQuantity(), entity.getRequestNo(), user.username(), now);
        entity.setStatus("RELEASED");
        entity.setUpdatedAt(now);
        reservationMapper.updateById(entity);

        WorkOrderEntity workOrder = workOrderMapper.selectById(entity.getWorkOrderId());
        if (workOrder != null && WorkOrderStatus.PENDING_PARTS.name().equals(workOrder.getStatus())
                && countActiveReservations(workOrder.getId()) == 0) {
            lifecycle.transition(workOrder, WorkOrderAction.PARTS_READY, user,
                    reason == null ? "备件已释放" : reason);
        }
        return toResponse(entity);
    }

    @Transactional
    public PartDtos.ReservationResponse returnPart(Long reservationId, String reason) {
        AuthenticatedUser user = dataScope.current();
        PartReservationEntity entity = requireReservation(reservationId);
        if ("RETURNED".equals(entity.getStatus())) {
            return toResponse(entity);
        }
        if (!"CONSUMED".equals(entity.getStatus())) {
            throw new ServiceFlowException(ErrorCode.PART_NOT_ELIGIBLE, "只有已领用备件可以归还");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        inventory.returnPart(entity.getWorkOrderId(), entity.getSparePartId(), entity.getWarehouseCode(),
                entity.getQuantity(), entity.getRequestNo(), user.username(), now);
        entity.setStatus("RETURNED");
        entity.setUpdatedAt(now);
        reservationMapper.updateById(entity);
        return toResponse(entity);
    }

    public List<PartDtos.ReservationResponse> list(Long workOrderId) {
        lifecycle.requireInScope(workOrderId);
        return reservationMapper.selectList(new LambdaQueryWrapper<PartReservationEntity>()
                        .eq(PartReservationEntity::getWorkOrderId, workOrderId)
                        .orderByDesc(PartReservationEntity::getId))
                .stream().map(this::toResponse).toList();
    }

    public List<PartDtos.MovementResponse> movements(Long workOrderId) {
        lifecycle.requireInScope(workOrderId);
        return movementMapper.selectList(new LambdaQueryWrapper<InventoryMovementEntity>()
                        .eq(InventoryMovementEntity::getWorkOrderId, workOrderId)
                        .orderByAsc(InventoryMovementEntity::getId))
                .stream().map(this::toMovement).toList();
    }

    private void validatePart(WorkOrderEntity workOrder, PartDtos.ReserveRequest request) {
        SparePartEntity part = sparePartMapper.selectById(request.sparePartId());
        if (part == null || !"ACTIVE".equals(part.getStatus())) {
            throw new ServiceFlowException(ErrorCode.PART_NOT_ELIGIBLE, "备件不存在或已停用");
        }
        Long modelId = productModelId(workOrder);
        Long compatible = compatibilityMapper.selectCount(
                new LambdaQueryWrapper<PartCompatibilityEntity>()
                        .eq(PartCompatibilityEntity::getSparePartId, request.sparePartId())
                        .eq(PartCompatibilityEntity::getProductModelId, modelId)
                        .eq(PartCompatibilityEntity::getCompatible, true));
        if (compatible == null || compatible == 0) {
            throw new ServiceFlowException(ErrorCode.PART_NOT_ELIGIBLE, "备件与工单产品型号不兼容");
        }
    }

    private Long productModelId(WorkOrderEntity workOrder) {
        try {
            JsonNode snapshot = objectMapper.readTree(workOrder.getProductSnapshotJson());
            JsonNode modelId = snapshot.path("productModelId");
            if (!modelId.isNumber()) {
                throw new ServiceFlowException(ErrorCode.PART_NOT_ELIGIBLE, "工单产品型号信息不完整");
            }
            return modelId.asLong();
        } catch (ServiceFlowException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ServiceFlowException(ErrorCode.PART_NOT_ELIGIBLE, "工单产品型号信息不完整");
        }
    }

    private void recordShortage(WorkOrderEntity workOrder, PartDtos.ReserveRequest request,
                                AuthenticatedUser user) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        ExceptionCaseEntity entity = new ExceptionCaseEntity();
        entity.setExceptionNo(numberGenerator.generate("EXC", "EXCEPTION_CASE"));
        entity.setWorkOrderId(workOrder.getId());
        entity.setExceptionType(ExceptionCaseEnums.ExceptionType.PART_SHORTAGE.name());
        entity.setTriggerReason("备件 " + request.sparePartId() + " 在仓库 " + request.warehouseCode()
                + " 可用库存不足，申请数量 " + request.quantity() + "，操作者 " + user.username());
        entity.setStatus(ExceptionCaseEnums.ExceptionStatus.OPEN.name());
        entity.setSeverity(ExceptionCaseEnums.Severity.MEDIUM.name());
        try {
            entity.setContextJson(objectMapper.writeValueAsString(Map.of(
                    "sparePartId", request.sparePartId(),
                    "warehouseCode", request.warehouseCode(),
                    "quantity", request.quantity())));
        } catch (Exception ex) {
            entity.setContextJson(null);
        }
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        exceptionCaseMapper.insert(entity);
    }

    private long countActiveReservations(Long workOrderId) {
        return reservationMapper.selectCount(new LambdaQueryWrapper<PartReservationEntity>()
                .eq(PartReservationEntity::getWorkOrderId, workOrderId)
                .eq(PartReservationEntity::getStatus, "RESERVED"));
    }

    private PartReservationEntity findByRequestNo(String requestNo) {
        return reservationMapper.selectOne(new LambdaQueryWrapper<PartReservationEntity>()
                .eq(PartReservationEntity::getRequestNo, requestNo)
                .last("LIMIT 1"));
    }

    private PartReservationEntity requireReservation(Long id) {
        PartReservationEntity entity = reservationMapper.selectById(id);
        if (entity == null) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "备件预占记录不存在");
        }
        return entity;
    }

    private PartDtos.ReservationResponse toResponse(PartReservationEntity entity) {
        return new PartDtos.ReservationResponse(entity.getId(), entity.getRequestNo(),
                entity.getWorkOrderId(), entity.getSparePartId(), entity.getWarehouseCode(),
                entity.getQuantity(), entity.getStatus(), entity.getReason(),
                Times.toInstantUtc(entity.getExpiresAt()), Times.toInstantUtc(entity.getCreatedAt()));
    }

    private PartDtos.MovementResponse toMovement(InventoryMovementEntity entity) {
        return new PartDtos.MovementResponse(entity.getId(), entity.getBusinessNo(),
                entity.getWorkOrderId(), entity.getSparePartId(), entity.getWarehouseCode(),
                entity.getMovementType(), entity.getQuantityDelta(), entity.getOnHandBefore(),
                entity.getOnHandAfter(), entity.getReservedBefore(), entity.getReservedAfter(),
                entity.getOperator(), Times.toInstantUtc(entity.getCreatedAt()));
    }
}