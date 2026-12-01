package com.serviceflow.workorder;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.masterdata.entity.CustomerEntity;
import com.serviceflow.masterdata.entity.CustomerProductEntity;
import com.serviceflow.masterdata.entity.EngineerEntity;
import com.serviceflow.masterdata.entity.ProductModelEntity;
import com.serviceflow.masterdata.mapper.CustomerMapper;
import com.serviceflow.masterdata.mapper.CustomerProductMapper;
import com.serviceflow.masterdata.mapper.EngineerMapper;
import com.serviceflow.masterdata.mapper.ProductModelMapper;
import com.serviceflow.servicerequest.ServiceRequestDtos;
import com.serviceflow.servicerequest.ServiceRequestEnums;
import com.serviceflow.servicerequest.ServiceRequestService;
import com.serviceflow.servicerequest.entity.ServiceRequestEntity;
import com.serviceflow.servicerequest.mapper.ServiceRequestMapper;
import com.serviceflow.shared.api.PageResponse;
import com.serviceflow.shared.api.PageSpec;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.util.SensitiveDataMasker;
import com.serviceflow.shared.util.Times;
import com.serviceflow.parts.CancelPreconditionService;
import com.serviceflow.shared.web.TraceContext;
import com.serviceflow.sla.SlaService;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import com.serviceflow.workorder.entity.WorkOrderStatusHistoryEntity;
import com.serviceflow.workorder.mapper.WorkOrderMapper;
import com.serviceflow.workorder.mapper.WorkOrderStatusHistoryMapper;
import com.serviceflow.workorder.warranty.WarrantyEvaluation;
import com.serviceflow.workorder.warranty.WarrantyService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class WorkOrderService {

    private final WorkOrderMapper workOrderMapper;
    private final WorkOrderStatusHistoryMapper statusHistoryMapper;
    private final ServiceRequestMapper serviceRequestMapper;
    private final CustomerMapper customerMapper;
    private final CustomerProductMapper customerProductMapper;
    private final ProductModelMapper productModelMapper;
    private final EngineerMapper engineerMapper;
    private final BusinessNumberGenerator businessNumberGenerator;
    private final WarrantyService warrantyService;
    private final WorkOrderStateMachine stateMachine;
    private final DataScopeResolver dataScope;
    private final PageSpec pageSpec;
    private final ServiceRequestService serviceRequestService;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;
    private final SlaService slaService;
    private final CancelPreconditionService cancelPreconditionService;
    private final TransactionTemplate transactionTemplate;

    public WorkOrderService(WorkOrderMapper workOrderMapper,
                            WorkOrderStatusHistoryMapper statusHistoryMapper,
                            ServiceRequestMapper serviceRequestMapper,
                            CustomerMapper customerMapper,
                            CustomerProductMapper customerProductMapper,
                            ProductModelMapper productModelMapper,
                            EngineerMapper engineerMapper,
                            BusinessNumberGenerator businessNumberGenerator,
                            WarrantyService warrantyService,
                            WorkOrderStateMachine stateMachine,
                            DataScopeResolver dataScope,
                            PageSpec pageSpec,
                            ServiceRequestService serviceRequestService,
                            ObjectMapper objectMapper,
                            ApplicationEventPublisher eventPublisher,
                            Clock clock,
                            SlaService slaService,
                            CancelPreconditionService cancelPreconditionService,
                            PlatformTransactionManager transactionManager) {
        this.workOrderMapper = workOrderMapper;
        this.statusHistoryMapper = statusHistoryMapper;
        this.serviceRequestMapper = serviceRequestMapper;
        this.customerMapper = customerMapper;
        this.customerProductMapper = customerProductMapper;
        this.productModelMapper = productModelMapper;
        this.engineerMapper = engineerMapper;
        this.businessNumberGenerator = businessNumberGenerator;
        this.warrantyService = warrantyService;
        this.stateMachine = stateMachine;
        this.dataScope = dataScope;
        this.pageSpec = pageSpec;
        this.serviceRequestService = serviceRequestService;
        this.objectMapper = objectMapper;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
        this.slaService = slaService;
        this.cancelPreconditionService = cancelPreconditionService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    
    public WorkOrderDtos.Response confirm(Long serviceRequestId,
                                          ServiceRequestDtos.ConfirmRequest request) {
        AuthenticatedUser user = dataScope.current();
        ServiceRequestEntity requestEntity = serviceRequestMapper.selectById(serviceRequestId);
        if (requestEntity == null) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "服务请求不存在");
        }
        dataScope.assertRegion(requestEntity.getRegionCode());

        String status = requestEntity.getStatus();
        if (ServiceRequestEnums.ServiceRequestStatus.CONVERTED.name().equals(status)) {
            return existingResponse(serviceRequestId);
        }
        if (ServiceRequestEnums.ServiceRequestStatus.CANCELLED.name().equals(status)) {
            throw new ServiceFlowException(ErrorCode.ILLEGAL_STATE_TRANSITION, "已取消的服务请求不能转工单");
        }

        String faultCategory = ServiceRequestEnums.canonical(
                ServiceRequestEnums.FaultCategory.class,
                firstNonBlank(request.faultCategory(), requestEntity.getFaultCategory()), "faultCategory");
        String priority = ServiceRequestEnums.canonical(
                ServiceRequestEnums.Priority.class, request.priorityConfirmed(), "priorityConfirmed");
        if (faultCategory == null || priority == null) {
            throw new ServiceFlowException(ErrorCode.SERVICE_REQUEST_INCOMPLETE,
                    "转工单前必须人工确认故障类别与优先级");
        }
        String faultDescription = firstNonBlank(request.faultDescription(),
                requestEntity.getRawDescription());
        assertComplete(requestEntity, faultCategory, priority);

        CustomerEntity customer = customerMapper.selectById(requestEntity.getCustomerId());
        CustomerProductEntity product = customerProductMapper.selectById(requestEntity.getCustomerProductId());
        if (customer == null || product == null) {
            throw new ServiceFlowException(ErrorCode.SERVICE_REQUEST_INCOMPLETE,
                    "客户或客户产品主数据已不存在，不能转工单");
        }
        ProductModelEntity model = productModelMapper.selectById(product.getProductModelId());
        WarrantyEvaluation warranty = warrantyService.evaluate(
                product.getId(), faultCategory, LocalDate.now(clock));

        Map<String, Object> customerSnapshot = customerSnapshot(customer, product);
        Map<String, Object> productSnapshot = productSnapshot(product, model);
        String contactJson = requestEntity.getContactSnapshotJson();
        String traceId = TraceContext.current();

        try {
            return transactionTemplate.execute(txStatus -> doConfirm(
                    requestEntity, request, user, faultCategory, priority, faultDescription,
                    customer, product, customerSnapshot, productSnapshot, contactJson,
                    warranty, traceId));
        } catch (DuplicateKeyException ex) {
            return existingResponse(serviceRequestId);
        }
    }

    private WorkOrderDtos.Response doConfirm(ServiceRequestEntity requestEntity,
                                            ServiceRequestDtos.ConfirmRequest request,
                                            AuthenticatedUser user,
                                            String faultCategory,
                                            String priority,
                                            String faultDescription,
                                            CustomerEntity customer,
                                            CustomerProductEntity product,
                                            Map<String, Object> customerSnapshot,
                                            Map<String, Object> productSnapshot,
                                            String contactJson,
                                            WarrantyEvaluation warranty,
                                            String traceId) {
        ServiceRequestEntity current = serviceRequestMapper.selectById(requestEntity.getId());
        if (current == null) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "服务请求不存在");
        }
        if (ServiceRequestEnums.ServiceRequestStatus.CONVERTED.name().equals(current.getStatus())) {
            return existingResponse(requestEntity.getId());
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        WorkOrderStateMachine.TransitionContext context = new WorkOrderStateMachine.TransitionContext(
                user.permissions(), true, priority, null, 0,
                user.userId(), null, false);
        WorkOrderStatus created = stateMachine.validate(null, WorkOrderAction.CREATE, context);
        WorkOrderStatus confirmed = stateMachine.validate(created, WorkOrderAction.CONFIRM, context);

        WorkOrderEntity entity = new WorkOrderEntity();
        entity.setWorkOrderNo(businessNumberGenerator.generate("WO", "WORK_ORDER"));
        entity.setServiceRequestId(requestEntity.getId());
        entity.setCustomerId(customer.getId());
        entity.setCustomerProductId(product.getId());
        entity.setCustomerSnapshotJson(toJson(customerSnapshot));
        entity.setProductSnapshotJson(toJson(productSnapshot));
        entity.setContactSnapshotJson(contactJson);
        entity.setFaultCategory(faultCategory);
        entity.setFaultDescription(faultDescription);
        entity.setPriority(priority);
        entity.setStatus(created.name());
        entity.setWarrantyStatus(warranty.status().name());
        entity.setWarrantyBasis(warranty.basis());
        entity.setRegionCode(customer.getRegionCode());
        entity.setReworkCount(0);
        entity.setExceptionFlags("");
        entity.setSubmittedAt(now);
        entity.setVersion(0);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        workOrderMapper.insert(entity);
        slaService.createForWorkOrder(entity, now);

        insertHistory(entity.getId(), null, created, WorkOrderAction.CREATE,
                null, user.username(), requestEntity.getRequestNo(), traceId, now);

        int rows = workOrderMapper.update(null, new LambdaUpdateWrapper<WorkOrderEntity>()
                .eq(WorkOrderEntity::getId, entity.getId())
                .eq(WorkOrderEntity::getStatus, created.name())
                .eq(WorkOrderEntity::getVersion, 0)
                .set(WorkOrderEntity::getStatus, confirmed.name())
                .set(WorkOrderEntity::getUpdatedAt, now)
                .setSql("version = version + 1"));
        if (rows != 1) {
            throw new ServiceFlowException(ErrorCode.CONCURRENT_MODIFICATION, "工单确认发生并发修改");
        }
        insertHistory(entity.getId(), created, confirmed, WorkOrderAction.CONFIRM,
                "人工确认优先级 " + priority, user.username(),
                requestEntity.getRequestNo(), traceId, now);

        ServiceRequestEntity update = new ServiceRequestEntity();
        update.setId(requestEntity.getId());
        update.setStatus(ServiceRequestEnums.ServiceRequestStatus.CONVERTED.name());
        update.setPriorityConfirmed(priority);
        update.setFaultCategory(faultCategory);
        update.setConfirmedBy(user.username());
        update.setConfirmedAt(now);
        update.setUpdatedAt(now);
        serviceRequestMapper.updateById(update);

        eventPublisher.publishEvent(new WorkOrderStatusChangedEvent(
                entity.getId(), entity.getWorkOrderNo(), null, created.name(),
                WorkOrderAction.CREATE.name(), null, user.username(), traceId));
        eventPublisher.publishEvent(new WorkOrderStatusChangedEvent(
                entity.getId(), entity.getWorkOrderNo(), created.name(), confirmed.name(),
                WorkOrderAction.CONFIRM.name(), "优先级 " + priority, user.username(), traceId));

        return toResponse(workOrderMapper.selectById(entity.getId()));
    }

    public WorkOrderDtos.Response cancel(Long workOrderId, WorkOrderDtos.CancelRequest request) {
        AuthenticatedUser user = dataScope.current();
        WorkOrderEntity entity = requireInScope(workOrderId);
        if (WorkOrderStatus.CANCELLED.name().equals(entity.getStatus())) {
            return toResponse(entity);
        }
        WorkOrderStatus from = WorkOrderStatus.valueOf(entity.getStatus());
        WorkOrderStateMachine.TransitionContext context = new WorkOrderStateMachine.TransitionContext(
                user.permissions(), true, null, request.reason(), entity.getVersion(),
                user.userId(), null, false);
        WorkOrderStatus target = stateMachine.validate(from, WorkOrderAction.CANCEL, context);
        String traceId = TraceContext.current();

        return transactionTemplate.execute(txStatus -> {
            WorkOrderEntity current = workOrderMapper.selectById(workOrderId);
            if (current == null) {
                throw new ServiceFlowException(ErrorCode.NOT_FOUND, "工单不存在");
            }
            if (WorkOrderStatus.CANCELLED.name().equals(current.getStatus())) {
                return toResponse(current);
            }
            cancelPreconditionService.checkAndRelease(current, user.username());
            WorkOrderStatus currentStatus = WorkOrderStatus.valueOf(current.getStatus());
            WorkOrderStateMachine.TransitionContext refreshed =
                    new WorkOrderStateMachine.TransitionContext(
                            user.permissions(), true, null, request.reason(), current.getVersion(),
                            user.userId(), null, false);
            WorkOrderStatus refreshedTarget =
                    stateMachine.validate(currentStatus, WorkOrderAction.CANCEL, refreshed);
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            int rows = workOrderMapper.update(null, new LambdaUpdateWrapper<WorkOrderEntity>()
                    .eq(WorkOrderEntity::getId, workOrderId)
                    .eq(WorkOrderEntity::getStatus, currentStatus.name())
                    .eq(WorkOrderEntity::getVersion, current.getVersion())
                    .set(WorkOrderEntity::getStatus, refreshedTarget.name())
                    .set(WorkOrderEntity::getCancelledAt, now)
                    .set(WorkOrderEntity::getCancelReason, request.reason())
                    .set(WorkOrderEntity::getUpdatedAt, now)
                    .setSql("version = version + 1"));
            if (rows != 1) {
                throw new ServiceFlowException(ErrorCode.CONCURRENT_MODIFICATION, "工单取消发生并发修改");
            }
            insertHistory(workOrderId, currentStatus, refreshedTarget, WorkOrderAction.CANCEL,
                    request.reason(), user.username(), current.getWorkOrderNo(), traceId, now);
            eventPublisher.publishEvent(new WorkOrderStatusChangedEvent(
                    workOrderId, current.getWorkOrderNo(), currentStatus.name(), refreshedTarget.name(),
                    WorkOrderAction.CANCEL.name(), request.reason(), user.username(), traceId));
            return toResponse(workOrderMapper.selectById(workOrderId));
        });
    }

    public PageResponse<WorkOrderDtos.Response> list(int page, int size, String status,
                                                     String priority, String region,
                                                     Long customerProductId) {
        pageSpec.validate(page, size);
        AuthenticatedUser user = dataScope.current();
        LambdaQueryWrapper<WorkOrderEntity> wrapper = new LambdaQueryWrapper<>();
        List<String> allowed = dataScope.regionFilterOrNull();
        if (allowed != null) {
            if (allowed.isEmpty()) {
                return PageResponse.of(List.of(), page, size, 0);
            }
            wrapper.in(WorkOrderEntity::getRegionCode, allowed);
        }
        if (user.isEngineer()) {
            List<Long> engineerIds = ownEngineerIds(user.userId());
            if (engineerIds.isEmpty()) {
                return PageResponse.of(List.of(), page, size, 0);
            }
            wrapper.in(WorkOrderEntity::getCurrentEngineerId, engineerIds);
        }
        if (hasText(status)) {
            wrapper.eq(WorkOrderEntity::getStatus,
                    ServiceRequestEnums.canonical(WorkOrderStatus.class, status, "status"));
        }
        if (hasText(priority)) {
            wrapper.eq(WorkOrderEntity::getPriority,
                    ServiceRequestEnums.canonical(ServiceRequestEnums.Priority.class, priority, "priority"));
        }
        if (hasText(region)) {
            wrapper.eq(WorkOrderEntity::getRegionCode, region);
        }
        if (customerProductId != null) {
            wrapper.eq(WorkOrderEntity::getCustomerProductId, customerProductId);
        }
        wrapper.orderByDesc(WorkOrderEntity::getCreatedAt).orderByAsc(WorkOrderEntity::getId);
        IPage<WorkOrderEntity> result = workOrderMapper.selectPage(new Page<>(page, size), wrapper);
        List<WorkOrderDtos.Response> items = result.getRecords().stream().map(this::toResponse).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    public WorkOrderDtos.Response getResponse(Long id) {
        return toResponse(requireInScope(id));
    }

    public PageResponse<WorkOrderDtos.TimelineEntry> timeline(Long id, int page, int size) {
        pageSpec.validate(page, size);
        WorkOrderEntity workOrder = requireInScope(id);
        List<WorkOrderDtos.TimelineEntry> entries = new ArrayList<>();
        ServiceRequestEntity serviceRequest = serviceRequestMapper.selectById(workOrder.getServiceRequestId());
        if (serviceRequest != null) {
            entries.add(new WorkOrderDtos.TimelineEntry(
                    "SERVICE_REQUEST_SUBMITTED", Times.toInstantUtc(serviceRequest.getSubmittedAt()),
                    "报修登记", "服务请求 " + serviceRequest.getRequestNo()
                    + " 来源 " + serviceRequest.getSource(),
                    serviceRequest.getCreatedBy(), null, null, serviceRequest.getRequestNo(), null));
        }
        List<WorkOrderStatusHistoryEntity> histories = statusHistoryMapper.selectList(
                new LambdaQueryWrapper<WorkOrderStatusHistoryEntity>()
                        .eq(WorkOrderStatusHistoryEntity::getWorkOrderId, id)
                        .orderByAsc(WorkOrderStatusHistoryEntity::getCreatedAt)
                        .orderByAsc(WorkOrderStatusHistoryEntity::getId)
                        .last("LIMIT 200"));
        for (WorkOrderStatusHistoryEntity history : histories) {
            entries.add(new WorkOrderDtos.TimelineEntry(
                    "STATUS_" + history.getAction(),
                    Times.toInstantUtc(history.getCreatedAt()),
                    "工单" + history.getAction(),
                    (history.getFromStatus() == null ? "创建" : history.getFromStatus())
                            + " → " + history.getToStatus()
                            + (history.getReason() == null ? "" : "；" + history.getReason()),
                    history.getOperator(), history.getFromStatus(), history.getToStatus(),
                    history.getRelatedId(), history.getTraceId()));
        }
        entries.sort(Comparator.comparing(WorkOrderDtos.TimelineEntry::occurredAt,
                Comparator.nullsLast(Comparator.naturalOrder())));
        int from = Math.min((page - 1) * size, entries.size());
        int to = Math.min(from + size, entries.size());
        return PageResponse.of(entries.subList(from, to), page, size, entries.size());
    }

    public WorkOrderEntity requireInScope(Long id) {
        WorkOrderEntity entity = workOrderMapper.selectById(id);
        if (entity == null) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "工单不存在");
        }
        dataScope.assertRegion(entity.getRegionCode());
        AuthenticatedUser user = dataScope.current();
        if (user.isEngineer()
                && (entity.getCurrentEngineerId() == null
                || !ownEngineerIds(user.userId()).contains(entity.getCurrentEngineerId()))) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "资源不存在或不在数据范围内");
        }
        return entity;
    }

    private List<Long> ownEngineerIds(Long userId) {
        return engineerMapper.selectList(new LambdaQueryWrapper<EngineerEntity>()
                        .eq(EngineerEntity::getUserId, userId)).stream()
                .map(EngineerEntity::getId).toList();
    }

    private WorkOrderDtos.Response existingResponse(Long serviceRequestId) {
        WorkOrderEntity entity = workOrderMapper.selectOne(new LambdaQueryWrapper<WorkOrderEntity>()
                .eq(WorkOrderEntity::getServiceRequestId, serviceRequestId));
        if (entity == null) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "服务请求尚未生成工单");
        }
        dataScope.assertRegion(entity.getRegionCode());
        return toResponse(entity);
    }

    private void assertComplete(ServiceRequestEntity entity, String faultCategory, String priority) {
        ServiceRequestDtos.ContactSnapshot contact = serviceRequestService.readContact(
                entity.getContactSnapshotJson());
        boolean incomplete = isBlank(entity.getRawDescription())
                || isBlank(entity.getReportedFault())
                || isBlank(entity.getContactSnapshotJson())
                || entity.getCustomerId() == null
                || entity.getCustomerProductId() == null
                || isBlank(entity.getRegionCode())
                || isBlank(entity.getSource())
                || faultCategory == null || priority == null
                || isBlank(contact.contactPhone()) || isBlank(contact.address());
        if (incomplete) {
            throw new ServiceFlowException(ErrorCode.SERVICE_REQUEST_INCOMPLETE,
                    "报修必填信息不完整，不能创建正式工单");
        }
    }

    private void insertHistory(Long workOrderId, WorkOrderStatus from, WorkOrderStatus to,
                               WorkOrderAction action, String reason, String operator,
                               String relatedId, String traceId, LocalDateTime now) {
        WorkOrderStatusHistoryEntity history = new WorkOrderStatusHistoryEntity();
        history.setWorkOrderId(workOrderId);
        history.setFromStatus(from == null ? null : from.name());
        history.setToStatus(to.name());
        history.setAction(action.name());
        history.setReason(reason);
        history.setOperator(operator);
        history.setRelatedId(relatedId);
        history.setTraceId(traceId);
        history.setCreatedAt(now);
        statusHistoryMapper.insert(history);
    }

    public WorkOrderDtos.Response toResponse(WorkOrderEntity entity) {
        ServiceRequestDtos.ContactSnapshot contact =
                serviceRequestService.readContact(entity.getContactSnapshotJson());
        return new WorkOrderDtos.Response(
                entity.getId(), entity.getWorkOrderNo(), entity.getServiceRequestId(),
                entity.getCustomerId(), entity.getCustomerProductId(),
                readMap(entity.getCustomerSnapshotJson()), readMap(entity.getProductSnapshotJson()),
                contact.contactName(),
                SensitiveDataMasker.maskPhone(contact.contactPhone()),
                SensitiveDataMasker.maskAddress(contact.address()),
                entity.getFaultCategory(), entity.getFaultDescription(), entity.getPriority(),
                entity.getStatus(), entity.getWarrantyStatus(), entity.getWarrantyBasis(),
                entity.getCurrentEngineerId(), entity.getRegionCode(), entity.getParentWorkOrderId(),
                entity.getReworkCount(), entity.getExceptionFlags(), entity.getVersion(),
                Times.toInstantUtc(entity.getSubmittedAt()), Times.toInstantUtc(entity.getFirstRespondedAt()),
                Times.toInstantUtc(entity.getRepairCompletedAt()), Times.toInstantUtc(entity.getClosedAt()),
                Times.toInstantUtc(entity.getCancelledAt()), entity.getCancelReason(),
                Times.toInstantUtc(entity.getCreatedAt()), Times.toInstantUtc(entity.getUpdatedAt()));
    }

    private Map<String, Object> customerSnapshot(CustomerEntity customer, CustomerProductEntity product) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("customerId", customer.getId());
        snapshot.put("customerNo", customer.getCustomerNo());
        snapshot.put("name", customer.getName());
        snapshot.put("customerType", customer.getCustomerType());
        snapshot.put("regionCode", customer.getRegionCode());
        snapshot.put("status", customer.getStatus());
        snapshot.put("customerProductId", product.getId());
        return snapshot;
    }

    private Map<String, Object> productSnapshot(CustomerProductEntity product, ProductModelEntity model) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("customerProductId", product.getId());
        snapshot.put("productModelId", product.getProductModelId());
        snapshot.put("serialNo", product.getSerialNo());
        snapshot.put("purchaseDate", product.getPurchaseDate() == null ? null : product.getPurchaseDate().toString());
        snapshot.put("deliveryDate", product.getDeliveryDate() == null ? null : product.getDeliveryDate().toString());
        snapshot.put("warrantyMonths", product.getWarrantyMonths());
        snapshot.put("extendedWarrantyEnd", product.getExtendedWarrantyEnd() == null
                ? null : product.getExtendedWarrantyEnd().toString());
        snapshot.put("regionCode", product.getRegionCode());
        snapshot.put("status", product.getStatus());
        if (model != null) {
            snapshot.put("modelCode", model.getModelCode());
            snapshot.put("modelName", model.getModelName());
            snapshot.put("category", model.getCategory());
            snapshot.put("brand", model.getBrand());
            snapshot.put("defaultWarrantyMonths", model.getDefaultWarrantyMonths());
        }
        return snapshot;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new ServiceFlowException(ErrorCode.INTERNAL_ERROR, "快照序列化失败");
        }
    }

    private Map<String, Object> readMap(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (JsonProcessingException ex) {
            throw new ServiceFlowException(ErrorCode.INTERNAL_ERROR, "快照不可解析");
        }
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
