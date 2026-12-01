package com.serviceflow.servicerequest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.audit.AuditService;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.masterdata.entity.CustomerEntity;
import com.serviceflow.masterdata.entity.CustomerProductEntity;
import com.serviceflow.masterdata.mapper.CustomerMapper;
import com.serviceflow.masterdata.mapper.CustomerProductMapper;
import com.serviceflow.servicerequest.entity.ServiceRequestEntity;
import com.serviceflow.servicerequest.mapper.ServiceRequestMapper;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.util.SensitiveDataMasker;
import com.serviceflow.shared.util.Times;
import com.serviceflow.workorder.BusinessNumberGenerator;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class ServiceRequestService {

    private final ServiceRequestMapper serviceRequestMapper;
    private final CustomerMapper customerMapper;
    private final CustomerProductMapper customerProductMapper;
    private final BusinessNumberGenerator businessNumberGenerator;
    private final DataScopeResolver dataScope;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    public ServiceRequestService(ServiceRequestMapper serviceRequestMapper,
                                 CustomerMapper customerMapper,
                                 CustomerProductMapper customerProductMapper,
                                 BusinessNumberGenerator businessNumberGenerator,
                                 DataScopeResolver dataScope,
                                 AuditService auditService,
                                 ObjectMapper objectMapper) {
        this.serviceRequestMapper = serviceRequestMapper;
        this.customerMapper = customerMapper;
        this.customerProductMapper = customerProductMapper;
        this.businessNumberGenerator = businessNumberGenerator;
        this.dataScope = dataScope;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    public ServiceRequestDtos.Response create(ServiceRequestDtos.CreateRequest request) {
        String operator = dataScope.current().username();
        Map<String, Object> auditParams = new LinkedHashMap<>();
        auditParams.put("customerId", request.customerId());
        auditParams.put("customerProductId", request.customerProductId());
        auditParams.put("source", request.source());
        try {
            CustomerEntity customer = customerMapper.selectById(request.customerId());
            if (customer == null) {
                throw new ServiceFlowException(ErrorCode.NOT_FOUND, "客户不存在");
            }
            dataScope.assertRegion(customer.getRegionCode());

            CustomerProductEntity customerProduct =
                    customerProductMapper.selectById(request.customerProductId());
            if (customerProduct == null || !request.customerId().equals(customerProduct.getCustomerId())) {
                throw new ServiceFlowException(ErrorCode.NOT_FOUND, "客户产品实例不存在或不属于该客户");
            }

            String source = ServiceRequestEnums.canonical(
                    ServiceRequestEnums.Source.class, request.source(), "source");
            String prioritySuggested = ServiceRequestEnums.canonical(
                    ServiceRequestEnums.Priority.class, request.prioritySuggested(), "prioritySuggested");
            String faultCategory = ServiceRequestEnums.canonical(
                    ServiceRequestEnums.FaultCategory.class, request.faultCategory(), "faultCategory");

            ServiceRequestDtos.ContactSnapshot contact = new ServiceRequestDtos.ContactSnapshot(
                    firstNonBlank(request.contactName(), customer.getContactName()),
                    firstNonBlank(request.contactPhone(), customer.getContactPhone()),
                    firstNonBlank(request.address(), customer.getAddress()));

            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            ServiceRequestEntity entity = new ServiceRequestEntity();
            entity.setRequestNo(businessNumberGenerator.generate("SR", "SERVICE_REQUEST"));
            entity.setCustomerId(customer.getId());
            entity.setCustomerProductId(customerProduct.getId());
            entity.setRegionCode(customer.getRegionCode());
            entity.setRawDescription(request.rawDescription());
            entity.setContactSnapshotJson(toJson(contact));
            entity.setReportedFault(request.reportedFault());
            entity.setFaultCategory(faultCategory);
            entity.setSource(source);
            entity.setPrioritySuggested(prioritySuggested);
            entity.setStatus(prioritySuggested != null && faultCategory != null
                    ? ServiceRequestEnums.ServiceRequestStatus.SUBMITTED.name()
                    : ServiceRequestEnums.ServiceRequestStatus.DRAFT.name());
            entity.setCreatedBy(operator);
            entity.setSubmittedAt(now);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            serviceRequestMapper.insert(entity);

            auditParams.put("requestNo", entity.getRequestNo());
            auditParams.put("status", entity.getStatus());
            auditService.recordCurrent("CREATE", "SERVICE_REQUEST",
                    String.valueOf(entity.getId()), "SUCCESS", auditParams);
            return toResponse(entity);
        } catch (RuntimeException ex) {
            auditService.recordCurrent("CREATE", "SERVICE_REQUEST", null, "FAILED", auditParams);
            throw ex;
        }
    }

    public ServiceRequestDtos.Response getResponse(Long id) {
        ServiceRequestEntity entity = serviceRequestMapper.selectById(id);
        if (entity == null) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "服务请求不存在");
        }
        dataScope.assertRegion(entity.getRegionCode());
        return toResponse(entity);
    }

    public ServiceRequestEntity getEntity(Long id) {
        return serviceRequestMapper.selectById(id);
    }

    public ServiceRequestDtos.ContactSnapshot readContact(String json) {
        try {
            return objectMapper.readValue(json, ServiceRequestDtos.ContactSnapshot.class);
        } catch (JsonProcessingException ex) {
            throw new ServiceFlowException(ErrorCode.INTERNAL_ERROR, "联系信息快照不可解析");
        }
    }

    public ServiceRequestDtos.Response toResponse(ServiceRequestEntity entity) {
        ServiceRequestDtos.ContactSnapshot contact = readContact(entity.getContactSnapshotJson());
        return new ServiceRequestDtos.Response(
                entity.getId(), entity.getRequestNo(), entity.getCustomerId(),
                entity.getCustomerProductId(), entity.getRegionCode(), entity.getRawDescription(),
                contact.contactName(),
                SensitiveDataMasker.maskPhone(contact.contactPhone()),
                SensitiveDataMasker.maskAddress(contact.address()),
                entity.getReportedFault(), entity.getFaultCategory(), entity.getSource(),
                entity.getPrioritySuggested(), entity.getPriorityConfirmed(), entity.getStatus(),
                entity.getCreatedBy(), entity.getConfirmedBy(),
                Times.toInstantUtc(entity.getSubmittedAt()), Times.toInstantUtc(entity.getConfirmedAt()),
                Times.toInstantUtc(entity.getCreatedAt()), Times.toInstantUtc(entity.getUpdatedAt()));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new ServiceFlowException(ErrorCode.INTERNAL_ERROR, "快照序列化失败");
        }
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }
}
