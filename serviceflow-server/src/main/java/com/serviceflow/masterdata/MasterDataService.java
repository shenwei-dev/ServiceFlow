package com.serviceflow.masterdata;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.serviceflow.audit.AuditService;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.masterdata.entity.CustomerEntity;
import com.serviceflow.masterdata.entity.CustomerProductEntity;
import com.serviceflow.masterdata.entity.EngineerEntity;
import com.serviceflow.masterdata.entity.EngineerSkillEntity;
import com.serviceflow.masterdata.entity.InventoryEntity;
import com.serviceflow.masterdata.entity.PartCompatibilityEntity;
import com.serviceflow.masterdata.entity.ProductModelEntity;
import com.serviceflow.masterdata.entity.SparePartEntity;
import com.serviceflow.masterdata.mapper.CustomerMapper;
import com.serviceflow.masterdata.mapper.CustomerProductMapper;
import com.serviceflow.masterdata.mapper.EngineerMapper;
import com.serviceflow.masterdata.mapper.EngineerSkillMapper;
import com.serviceflow.masterdata.mapper.InventoryMapper;
import com.serviceflow.masterdata.mapper.PartCompatibilityMapper;
import com.serviceflow.masterdata.mapper.ProductModelMapper;
import com.serviceflow.masterdata.mapper.SparePartMapper;
import com.serviceflow.shared.api.PageResponse;
import com.serviceflow.shared.api.PageSpec;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.util.SensitiveDataMasker;
import com.serviceflow.shared.util.Times;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class MasterDataService {

    private static final Logger log = LoggerFactory.getLogger(MasterDataService.class);

    private final CustomerMapper customerMapper;
    private final ProductModelMapper productModelMapper;
    private final CustomerProductMapper customerProductMapper;
    private final EngineerMapper engineerMapper;
    private final EngineerSkillMapper engineerSkillMapper;
    private final SparePartMapper sparePartMapper;
    private final PartCompatibilityMapper partCompatibilityMapper;
    private final InventoryMapper inventoryMapper;
    private final DataScopeResolver dataScope;
    private final AuditService auditService;
    private final PageSpec pageSpec;

    public MasterDataService(CustomerMapper customerMapper,
                             ProductModelMapper productModelMapper,
                             CustomerProductMapper customerProductMapper,
                             EngineerMapper engineerMapper,
                             EngineerSkillMapper engineerSkillMapper,
                             SparePartMapper sparePartMapper,
                             PartCompatibilityMapper partCompatibilityMapper,
                             InventoryMapper inventoryMapper,
                             DataScopeResolver dataScope,
                             AuditService auditService,
                             PageSpec pageSpec) {
        this.customerMapper = customerMapper;
        this.productModelMapper = productModelMapper;
        this.customerProductMapper = customerProductMapper;
        this.engineerMapper = engineerMapper;
        this.engineerSkillMapper = engineerSkillMapper;
        this.sparePartMapper = sparePartMapper;
        this.partCompatibilityMapper = partCompatibilityMapper;
        this.inventoryMapper = inventoryMapper;
        this.dataScope = dataScope;
        this.auditService = auditService;
        this.pageSpec = pageSpec;
    }

    public PageResponse<MasterDataDtos.CustomerResponse> listCustomers(int page, int size,
                                                                      String region, String status) {
        pageSpec.validate(page, size);
        LambdaQueryWrapper<CustomerEntity> wrapper = new LambdaQueryWrapper<>();
        List<String> allowed = dataScope.regionFilterOrNull();
        if (allowed != null) {
            if (allowed.isEmpty()) {
                return PageResponse.of(List.of(), page, size, 0);
            }
            wrapper.in(CustomerEntity::getRegionCode, allowed);
        }
        if (hasText(region)) {
            wrapper.eq(CustomerEntity::getRegionCode, region);
        }
        if (hasText(status)) {
            wrapper.eq(CustomerEntity::getStatus,
                    MasterDataEnums.canonical(MasterDataEnums.CustomerStatus.class, status, "status"));
        }
        wrapper.orderByAsc(CustomerEntity::getId);
        IPage<CustomerEntity> result = customerMapper.selectPage(new Page<>(page, size), wrapper);
        List<MasterDataDtos.CustomerResponse> items = result.getRecords().stream()
                .map(this::toCustomerResponse).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    public MasterDataDtos.CustomerResponse getCustomer(Long id) {
        CustomerEntity entity = customerMapper.selectById(id);
        if (entity == null) {
            throw notFound("客户不存在");
        }
        dataScope.assertRegion(entity.getRegionCode());
        return toCustomerResponse(entity);
    }

    public MasterDataDtos.CustomerResponse createCustomer(MasterDataDtos.CustomerCreateRequest req) {
        Map<String, Object> params = maskedCustomerParams(req.customerNo(), req.contactPhone(),
                req.address(), req.regionCode(), req.status());
        try {
            String customerType = MasterDataEnums.canonical(
                    MasterDataEnums.CustomerType.class, req.customerType(), "customerType");
            String status = MasterDataEnums.canonicalOrDefault(
                    MasterDataEnums.CustomerStatus.class, req.status(), "ACTIVE", "status");
            assertRegionWritable(req.regionCode());
            if (customerMapper.selectCount(new LambdaQueryWrapper<CustomerEntity>()
                    .eq(CustomerEntity::getCustomerNo, req.customerNo())) > 0) {
                throw new ServiceFlowException(ErrorCode.CONFLICT, "客户编号已存在");
            }
            CustomerEntity entity = new CustomerEntity();
            entity.setCustomerNo(req.customerNo());
            entity.setName(req.name());
            entity.setCustomerType(customerType);
            entity.setContactName(req.contactName());
            entity.setContactPhone(req.contactPhone());
            entity.setRegionCode(req.regionCode());
            entity.setAddress(req.address());
            entity.setStatus(status);
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            customerMapper.insert(entity);
            audit("CREATE", "CUSTOMER", String.valueOf(entity.getId()), "SUCCESS", params);
            return toCustomerResponse(entity);
        } catch (DuplicateKeyException ex) {
            audit("CREATE", "CUSTOMER", null, "FAILED", params);
            throw new ServiceFlowException(ErrorCode.CONFLICT, "客户编号已存在");
        } catch (RuntimeException ex) {
            audit("CREATE", "CUSTOMER", null, "FAILED", params);
            throw ex;
        }
    }

    public MasterDataDtos.CustomerResponse updateCustomer(Long id, MasterDataDtos.CustomerUpdateRequest req) {
        Map<String, Object> params = maskedCustomerParams(null, req.contactPhone(),
                req.address(), req.regionCode(), req.status());
        try {
            CustomerEntity entity = customerMapper.selectById(id);
            if (entity == null) {
                throw notFound("客户不存在");
            }
            dataScope.assertRegion(entity.getRegionCode());
            String customerType = MasterDataEnums.canonical(
                    MasterDataEnums.CustomerType.class, req.customerType(), "customerType");
            String status = MasterDataEnums.canonical(
                    MasterDataEnums.CustomerStatus.class, req.status(), "status");
            assertRegionWritable(req.regionCode());
            entity.setName(req.name());
            entity.setCustomerType(customerType);
            entity.setContactName(req.contactName());
            entity.setContactPhone(req.contactPhone());
            entity.setRegionCode(req.regionCode());
            entity.setAddress(req.address());
            entity.setStatus(status);
            entity.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
            customerMapper.updateById(entity);
            audit("UPDATE", "CUSTOMER", String.valueOf(id), "SUCCESS", params);
            return toCustomerResponse(entity);
        } catch (RuntimeException ex) {
            audit("UPDATE", "CUSTOMER", String.valueOf(id), "FAILED", params);
            throw ex;
        }
    }

    public PageResponse<MasterDataDtos.CustomerProductResponse> listCustomerProducts(
            Long customerId, int page, int size) {
        pageSpec.validate(page, size);
        CustomerEntity customer = customerMapper.selectById(customerId);
        if (customer == null) {
            throw notFound("客户不存在");
        }
        dataScope.assertRegion(customer.getRegionCode());

        LambdaQueryWrapper<CustomerProductEntity> wrapper = new LambdaQueryWrapper<CustomerProductEntity>()
                .eq(CustomerProductEntity::getCustomerId, customerId);
        List<String> allowed = dataScope.regionFilterOrNull();
        if (allowed != null) {
            if (allowed.isEmpty()) {
                return PageResponse.of(List.of(), page, size, 0);
            }
            wrapper.in(CustomerProductEntity::getRegionCode, allowed);
        }
        wrapper.orderByAsc(CustomerProductEntity::getId);
        IPage<CustomerProductEntity> result = customerProductMapper.selectPage(new Page<>(page, size), wrapper);
        Set<Long> modelIds = result.getRecords().stream()
                .map(CustomerProductEntity::getProductModelId).collect(Collectors.toSet());
        Map<Long, ProductModelEntity> models = loadProductModels(modelIds);
        List<MasterDataDtos.CustomerProductResponse> items = result.getRecords().stream()
                .map(entity -> toCustomerProductResponse(entity, models)).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    public MasterDataDtos.CustomerProductResponse createCustomerProduct(
            Long customerId, MasterDataDtos.CustomerProductCreateRequest req) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("customerId", customerId);
        params.put("productModelId", req.productModelId());
        params.put("serialNo", req.serialNo());
        params.put("status", req.status());
        try {
            CustomerEntity customer = customerMapper.selectById(customerId);
            if (customer == null) {
                throw notFound("客户不存在");
            }
            dataScope.assertRegion(customer.getRegionCode());
            ProductModelEntity model = productModelMapper.selectById(req.productModelId());
            if (model == null) {
                throw notFound("产品型号不存在");
            }
            String status = MasterDataEnums.canonicalOrDefault(
                    MasterDataEnums.CustomerProductStatus.class, req.status(), "ACTIVE", "status");
            Long duplicate = customerProductMapper.selectCount(new LambdaQueryWrapper<CustomerProductEntity>()
                    .eq(CustomerProductEntity::getProductModelId, req.productModelId())
                    .eq(CustomerProductEntity::getSerialNo, req.serialNo()));
            if (duplicate != null && duplicate > 0) {
                throw new ServiceFlowException(ErrorCode.CONFLICT, "序列号在所属产品范围内已存在");
            }
            CustomerProductEntity entity = new CustomerProductEntity();
            entity.setCustomerId(customerId);
            entity.setProductModelId(req.productModelId());
            entity.setSerialNo(req.serialNo());
            entity.setPurchaseDate(req.purchaseDate());
            entity.setDeliveryDate(req.deliveryDate());
            entity.setWarrantyMonths(req.warrantyMonths());
            entity.setExtendedWarrantyEnd(req.extendedWarrantyEnd());
            entity.setRegionCode(customer.getRegionCode());
            entity.setStatus(status);
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            customerProductMapper.insert(entity);
            audit("CREATE", "CUSTOMER_PRODUCT", String.valueOf(entity.getId()), "SUCCESS", params);
            return toCustomerProductResponse(entity, Map.of(model.getId(), model));
        } catch (DuplicateKeyException ex) {
            audit("CREATE", "CUSTOMER_PRODUCT", null, "FAILED", params);
            throw new ServiceFlowException(ErrorCode.CONFLICT, "序列号在所属产品范围内已存在");
        } catch (RuntimeException ex) {
            audit("CREATE", "CUSTOMER_PRODUCT", null, "FAILED", params);
            throw ex;
        }
    }

    public PageResponse<MasterDataDtos.ProductModelResponse> listProductModels(int page, int size) {
        pageSpec.validate(page, size);
        IPage<ProductModelEntity> result = productModelMapper.selectPage(
                new Page<>(page, size),
                new LambdaQueryWrapper<ProductModelEntity>().orderByAsc(ProductModelEntity::getId));
        List<MasterDataDtos.ProductModelResponse> items = result.getRecords().stream()
                .map(this::toProductModelResponse).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    public MasterDataDtos.ProductModelResponse createProductModel(MasterDataDtos.ProductModelCreateRequest req) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("modelCode", req.modelCode());
        params.put("category", req.category());
        params.put("status", req.status());
        try {
            String status = MasterDataEnums.canonicalOrDefault(
                    MasterDataEnums.ProductModelStatus.class, req.status(), "ACTIVE", "status");
            if (productModelMapper.selectCount(new LambdaQueryWrapper<ProductModelEntity>()
                    .eq(ProductModelEntity::getModelCode, req.modelCode())) > 0) {
                throw new ServiceFlowException(ErrorCode.CONFLICT, "产品型号编码已存在");
            }
            ProductModelEntity entity = new ProductModelEntity();
            entity.setModelCode(req.modelCode());
            entity.setModelName(req.modelName());
            entity.setCategory(req.category());
            entity.setBrand(req.brand());
            entity.setDefaultWarrantyMonths(req.defaultWarrantyMonths());
            entity.setStatus(status);
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            productModelMapper.insert(entity);
            audit("CREATE", "PRODUCT_MODEL", String.valueOf(entity.getId()), "SUCCESS", params);
            return toProductModelResponse(entity);
        } catch (DuplicateKeyException ex) {
            audit("CREATE", "PRODUCT_MODEL", null, "FAILED", params);
            throw new ServiceFlowException(ErrorCode.CONFLICT, "产品型号编码已存在");
        } catch (RuntimeException ex) {
            audit("CREATE", "PRODUCT_MODEL", null, "FAILED", params);
            throw ex;
        }
    }

    public PageResponse<MasterDataDtos.EngineerResponse> listEngineers(int page, int size) {
        pageSpec.validate(page, size);
        AuthenticatedUser user = dataScope.current();
        LambdaQueryWrapper<EngineerEntity> wrapper = new LambdaQueryWrapper<>();
        if (user.isEngineer()) {
            wrapper.eq(EngineerEntity::getUserId, user.userId());
        } else {
            List<String> allowed = dataScope.regionFilterOrNull();
            if (allowed != null) {
                if (allowed.isEmpty()) {
                    return PageResponse.of(List.of(), page, size, 0);
                }
                wrapper.in(EngineerEntity::getRegionCode, allowed);
            }
        }
        wrapper.orderByAsc(EngineerEntity::getId);
        IPage<EngineerEntity> result = engineerMapper.selectPage(new Page<>(page, size), wrapper);
        List<MasterDataDtos.EngineerResponse> items = result.getRecords().stream()
                .map(this::toEngineerResponse).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    public MasterDataDtos.EngineerResponse getEngineer(Long id) {
        EngineerEntity entity = engineerMapper.selectById(id);
        if (entity == null) {
            throw notFound("工程师不存在");
        }
        dataScope.assertRegion(entity.getRegionCode());
        dataScope.assertEngineerCanRead(dataScope.current().userId(), entity.getUserId());
        return toEngineerResponse(entity);
    }

    public PageResponse<MasterDataDtos.EngineerSkillResponse> listEngineerSkills(
            Long engineerId, int page, int size) {
        getEngineer(engineerId);
        pageSpec.validate(page, size);
        IPage<EngineerSkillEntity> result = engineerSkillMapper.selectPage(
                new Page<>(page, size),
                new LambdaQueryWrapper<EngineerSkillEntity>()
                        .eq(EngineerSkillEntity::getEngineerId, engineerId)
                        .orderByAsc(EngineerSkillEntity::getId));
        List<MasterDataDtos.EngineerSkillResponse> items = result.getRecords().stream()
                .map(this::toEngineerSkillResponse).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    public PageResponse<MasterDataDtos.SparePartResponse> listSpareParts(int page, int size) {
        pageSpec.validate(page, size);
        IPage<SparePartEntity> result = sparePartMapper.selectPage(
                new Page<>(page, size),
                new LambdaQueryWrapper<SparePartEntity>().orderByAsc(SparePartEntity::getId));
        Set<Long> ids = result.getRecords().stream()
                .map(SparePartEntity::getId).collect(Collectors.toSet());
        Map<Long, List<MasterDataDtos.InventoryResponse>> inventories = loadInventories(ids);
        List<MasterDataDtos.SparePartResponse> items = result.getRecords().stream()
                .map(entity -> toSparePartResponse(entity,
                        inventories.getOrDefault(entity.getId(), List.of()))).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    public MasterDataDtos.SparePartResponse getSparePart(Long id) {
        SparePartEntity entity = sparePartMapper.selectById(id);
        if (entity == null) {
            throw notFound("备件不存在");
        }
        List<MasterDataDtos.InventoryResponse> inventories =
                loadInventories(Set.of(id)).getOrDefault(id, List.of());
        return toSparePartResponse(entity, inventories);
    }

    public MasterDataDtos.SparePartResponse createSparePart(MasterDataDtos.SparePartCreateRequest req) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("partCode", req.partCode());
        params.put("unit", req.unit());
        params.put("status", req.status());
        try {
            String status = MasterDataEnums.canonicalOrDefault(
                    MasterDataEnums.SparePartStatus.class, req.status(), "ACTIVE", "status");
            if (sparePartMapper.selectCount(new LambdaQueryWrapper<SparePartEntity>()
                    .eq(SparePartEntity::getPartCode, req.partCode())) > 0) {
                throw new ServiceFlowException(ErrorCode.CONFLICT, "备件编码已存在");
            }
            SparePartEntity entity = new SparePartEntity();
            entity.setPartCode(req.partCode());
            entity.setPartName(req.partName());
            entity.setSpecification(req.specification());
            entity.setUnit(req.unit());
            entity.setStatus(status);
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            sparePartMapper.insert(entity);
            audit("CREATE", "SPARE_PART", String.valueOf(entity.getId()), "SUCCESS", params);
            return toSparePartResponse(entity, List.of());
        } catch (DuplicateKeyException ex) {
            audit("CREATE", "SPARE_PART", null, "FAILED", params);
            throw new ServiceFlowException(ErrorCode.CONFLICT, "备件编码已存在");
        } catch (RuntimeException ex) {
            audit("CREATE", "SPARE_PART", null, "FAILED", params);
            throw ex;
        }
    }

    public PageResponse<MasterDataDtos.PartCompatibilityResponse> listCompatibilities(
            Long sparePartId, int page, int size) {
        pageSpec.validate(page, size);
        if (sparePartMapper.selectById(sparePartId) == null) {
            throw notFound("备件不存在");
        }
        IPage<PartCompatibilityEntity> result = partCompatibilityMapper.selectPage(
                new Page<>(page, size),
                new LambdaQueryWrapper<PartCompatibilityEntity>()
                        .eq(PartCompatibilityEntity::getSparePartId, sparePartId)
                        .orderByAsc(PartCompatibilityEntity::getId));
        Set<Long> modelIds = result.getRecords().stream()
                .map(PartCompatibilityEntity::getProductModelId).collect(Collectors.toSet());
        Map<Long, ProductModelEntity> models = loadProductModels(modelIds);
        List<MasterDataDtos.PartCompatibilityResponse> items = result.getRecords().stream()
                .map(entity -> toPartCompatibilityResponse(entity, models)).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    public PageResponse<MasterDataDtos.InventoryResponse> listInventory(
            Long sparePartId, int page, int size) {
        pageSpec.validate(page, size);
        if (sparePartMapper.selectById(sparePartId) == null) {
            throw notFound("备件不存在");
        }
        IPage<InventoryEntity> result = inventoryMapper.selectPage(
                new Page<>(page, size),
                new LambdaQueryWrapper<InventoryEntity>()
                        .eq(InventoryEntity::getSparePartId, sparePartId)
                        .orderByAsc(InventoryEntity::getWarehouseCode));
        List<MasterDataDtos.InventoryResponse> items = result.getRecords().stream()
                .map(this::toInventoryResponse).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    private void assertRegionWritable(String regionCode) {
        List<String> allowed = dataScope.regionFilterOrNull();
        if (allowed != null && (regionCode == null || !allowed.contains(regionCode))) {
            throw new ServiceFlowException(ErrorCode.FORBIDDEN, "不允许维护数据范围外的主数据");
        }
    }

    private Map<Long, ProductModelEntity> loadProductModels(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return productModelMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(ProductModelEntity::getId, Function.identity()));
    }

    private Map<Long, List<MasterDataDtos.InventoryResponse>> loadInventories(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<InventoryEntity> rows = inventoryMapper.selectList(
                new LambdaQueryWrapper<InventoryEntity>()
                        .in(InventoryEntity::getSparePartId, ids)
                        .orderByAsc(InventoryEntity::getWarehouseCode));
        Map<Long, List<MasterDataDtos.InventoryResponse>> result = new HashMap<>();
        for (InventoryEntity row : rows) {
            result.computeIfAbsent(row.getSparePartId(), key -> new ArrayList<>())
                    .add(toInventoryResponse(row));
        }
        return result;
    }

    private void audit(String action, String resource, String resourceId,
                       String result, Object maskedParams) {
        try {
            auditService.recordCurrent(action, resource, resourceId, result, maskedParams);
        } catch (RuntimeException ex) {
            log.warn("审计写入失败，不回滚已提交的业务变更: {}", ex.getMessage());
        }
    }

    private MasterDataDtos.CustomerResponse toCustomerResponse(CustomerEntity e) {
        return new MasterDataDtos.CustomerResponse(
                e.getId(), e.getCustomerNo(), e.getName(), e.getCustomerType(), e.getContactName(),
                SensitiveDataMasker.maskPhone(e.getContactPhone()), e.getRegionCode(),
                SensitiveDataMasker.maskAddress(e.getAddress()), e.getStatus(),
                Times.toInstantUtc(e.getCreatedAt()), Times.toInstantUtc(e.getUpdatedAt()));
    }

    private MasterDataDtos.CustomerProductResponse toCustomerProductResponse(
            CustomerProductEntity e, Map<Long, ProductModelEntity> models) {
        ProductModelEntity model = models.get(e.getProductModelId());
        return new MasterDataDtos.CustomerProductResponse(
                e.getId(), e.getCustomerId(), e.getProductModelId(),
                model == null ? null : model.getModelCode(),
                model == null ? null : model.getModelName(),
                e.getSerialNo(), e.getPurchaseDate(), e.getDeliveryDate(), e.getWarrantyMonths(),
                e.getExtendedWarrantyEnd(), e.getRegionCode(), e.getStatus(),
                Times.toInstantUtc(e.getCreatedAt()), Times.toInstantUtc(e.getUpdatedAt()));
    }

    private MasterDataDtos.ProductModelResponse toProductModelResponse(ProductModelEntity e) {
        return new MasterDataDtos.ProductModelResponse(
                e.getId(), e.getModelCode(), e.getModelName(), e.getCategory(), e.getBrand(),
                e.getDefaultWarrantyMonths(), e.getStatus(),
                Times.toInstantUtc(e.getCreatedAt()), Times.toInstantUtc(e.getUpdatedAt()));
    }

    private MasterDataDtos.EngineerResponse toEngineerResponse(EngineerEntity e) {
        return new MasterDataDtos.EngineerResponse(
                e.getId(), e.getUserId(), e.getEngineerNo(), e.getEngineerName(), e.getRegionCode(),
                e.getMaxActiveOrders(), e.getActiveOrderCount(), e.getEmploymentStatus(),
                e.getAcceptingOrders(), Times.toInstantUtc(e.getCreatedAt()),
                Times.toInstantUtc(e.getUpdatedAt()));
    }

    private MasterDataDtos.EngineerSkillResponse toEngineerSkillResponse(EngineerSkillEntity e) {
        return new MasterDataDtos.EngineerSkillResponse(
                e.getProductCategory(), e.getSkillType(), e.getSkillLevel(), e.getCertified());
    }

    private MasterDataDtos.SparePartResponse toSparePartResponse(
            SparePartEntity e, List<MasterDataDtos.InventoryResponse> inventories) {
        return new MasterDataDtos.SparePartResponse(
                e.getId(), e.getPartCode(), e.getPartName(), e.getSpecification(), e.getUnit(),
                e.getStatus(), inventories, Times.toInstantUtc(e.getCreatedAt()),
                Times.toInstantUtc(e.getUpdatedAt()));
    }

    private MasterDataDtos.InventoryResponse toInventoryResponse(InventoryEntity e) {
        return new MasterDataDtos.InventoryResponse(
                e.getWarehouseCode(), e.getSparePartId(), e.getOnHandStock(), e.getReservedStock(),
                InventoryCalculator.available(e.getOnHandStock(), e.getReservedStock()), e.getVersion());
    }

    private MasterDataDtos.PartCompatibilityResponse toPartCompatibilityResponse(
            PartCompatibilityEntity e, Map<Long, ProductModelEntity> models) {
        ProductModelEntity model = models.get(e.getProductModelId());
        return new MasterDataDtos.PartCompatibilityResponse(
                e.getProductModelId(), model == null ? null : model.getModelCode(),
                model == null ? null : model.getModelName(), e.getCompatible(), e.getNote());
    }

    private static Map<String, Object> maskedCustomerParams(String customerNo, String phone,
                                                            String address, String regionCode,
                                                            String status) {
        Map<String, Object> params = new LinkedHashMap<>();
        if (customerNo != null) {
            params.put("customerNo", customerNo);
        }
        params.put("contactPhone", SensitiveDataMasker.maskPhone(phone));
        params.put("address", SensitiveDataMasker.maskAddress(address));
        params.put("regionCode", regionCode);
        params.put("status", status);
        return params;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static ServiceFlowException notFound(String message) {
        return new ServiceFlowException(ErrorCode.NOT_FOUND, message);
    }
}
