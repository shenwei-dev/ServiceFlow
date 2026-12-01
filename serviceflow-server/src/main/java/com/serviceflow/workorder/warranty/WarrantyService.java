package com.serviceflow.workorder.warranty;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.serviceflow.masterdata.entity.CustomerProductEntity;
import com.serviceflow.masterdata.entity.ProductModelEntity;
import com.serviceflow.masterdata.mapper.CustomerProductMapper;
import com.serviceflow.masterdata.mapper.ProductModelMapper;
import com.serviceflow.workorder.warranty.entity.ServiceContractEntity;
import com.serviceflow.workorder.warranty.entity.WarrantyExclusionEntity;
import com.serviceflow.workorder.warranty.mapper.ServiceContractMapper;
import com.serviceflow.workorder.warranty.mapper.WarrantyExclusionMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;






@Service
public class WarrantyService {

    private static final int MAX_BASIS_LENGTH = 500;

    private final CustomerProductMapper customerProductMapper;
    private final ProductModelMapper productModelMapper;
    private final WarrantyExclusionMapper warrantyExclusionMapper;
    private final ServiceContractMapper serviceContractMapper;

    public WarrantyService(CustomerProductMapper customerProductMapper,
                           ProductModelMapper productModelMapper,
                           WarrantyExclusionMapper warrantyExclusionMapper,
                           ServiceContractMapper serviceContractMapper) {
        this.customerProductMapper = customerProductMapper;
        this.productModelMapper = productModelMapper;
        this.warrantyExclusionMapper = warrantyExclusionMapper;
        this.serviceContractMapper = serviceContractMapper;
    }

    public WarrantyEvaluation evaluate(Long customerProductId, String faultCategory,
                                       LocalDate referenceDate) {
        CustomerProductEntity product = customerProductId == null
                ? null : customerProductMapper.selectById(customerProductId);
        if (product == null) {
            return unknown(List.of("customerProduct"));
        }

        List<String> missing = new ArrayList<>();
        if (isBlank(product.getSerialNo())) {
            missing.add("serialNo");
        }
        if (product.getPurchaseDate() == null) {
            missing.add("purchaseDate");
        }
        if (product.getDeliveryDate() == null) {
            missing.add("deliveryDate");
        }
        if (isBlank(faultCategory)) {
            missing.add("faultCategory");
        }

        ProductModelEntity model = productModelMapper.selectById(product.getProductModelId());
        Integer warrantyMonths = product.getWarrantyMonths() != null
                ? product.getWarrantyMonths()
                : (model == null ? null : model.getDefaultWarrantyMonths());
        if (warrantyMonths == null || warrantyMonths <= 0) {
            missing.add("warrantyMonths");
        }
        if (!missing.isEmpty()) {
            return unknown(missing);
        }

        LocalDate start = product.getPurchaseDate().isAfter(product.getDeliveryDate())
                ? product.getPurchaseDate() : product.getDeliveryDate();
        if (referenceDate.isBefore(start)) {
            return unknown(List.of("referenceDateBeforeWarrantyStart"));
        }
        LocalDate standardEnd = start.plusMonths(warrantyMonths);
        boolean covered = !referenceDate.isAfter(standardEnd);
        StringBuilder basis = new StringBuilder("标准保修起算 ")
                .append(start).append(" + ").append(warrantyMonths)
                .append(" 月，到期 ").append(standardEnd);

        if (!covered && product.getExtendedWarrantyEnd() != null
                && !referenceDate.isAfter(product.getExtendedWarrantyEnd())) {
            covered = true;
            basis.append("；延保覆盖至 ").append(product.getExtendedWarrantyEnd());
        }

        String productCategory = model == null ? null : model.getCategory();
        if (!covered && hasActiveContract(product.getId(), referenceDate)) {
            covered = true;
            basis.append("；特殊服务合同覆盖 ");
        }

        if (hasExclusion(productCategory, faultCategory, referenceDate)) {
            return new WarrantyEvaluation(WarrantyStatus.OUT_OF_WARRANTY,
                    truncate(basis.append("；命中政策排除项，不属于保修范围").toString()), List.of());
        }

        return new WarrantyEvaluation(
                covered ? WarrantyStatus.IN_WARRANTY : WarrantyStatus.OUT_OF_WARRANTY,
                truncate(basis.toString()), List.of());
    }

    private boolean hasActiveContract(Long customerProductId, LocalDate referenceDate) {
        Long count = serviceContractMapper.selectCount(
                new LambdaQueryWrapper<ServiceContractEntity>()
                        .eq(ServiceContractEntity::getCustomerProductId, customerProductId)
                        .eq(ServiceContractEntity::getStatus, "ACTIVE")
                        .le(ServiceContractEntity::getCoverageStart, referenceDate)
                        .ge(ServiceContractEntity::getCoverageEnd, referenceDate));
        return count != null && count > 0;
    }

    private boolean hasExclusion(String productCategory, String faultCategory,
                                 LocalDate referenceDate) {
        LambdaQueryWrapper<WarrantyExclusionEntity> wrapper =
                new LambdaQueryWrapper<WarrantyExclusionEntity>()
                        .eq(WarrantyExclusionEntity::getStatus, "ACTIVE")
                        .eq(WarrantyExclusionEntity::getFaultCategory, faultCategory)
                        .le(WarrantyExclusionEntity::getEffectiveFrom, referenceDate)
                        .and(q -> q.isNull(WarrantyExclusionEntity::getEffectiveTo)
                                .or().ge(WarrantyExclusionEntity::getEffectiveTo, referenceDate));
        if (productCategory == null) {
            wrapper.eq(WarrantyExclusionEntity::getProductCategory, "*");
        } else {
            wrapper.and(q -> q.eq(WarrantyExclusionEntity::getProductCategory, "*")
                    .or().eq(WarrantyExclusionEntity::getProductCategory, productCategory));
        }
        Long count = warrantyExclusionMapper.selectCount(wrapper);
        return count != null && count > 0;
    }

    private static WarrantyEvaluation unknown(List<String> missing) {
        return new WarrantyEvaluation(WarrantyStatus.UNKNOWN,
                "信息不足，不能默认免费或收费：" + String.join(",", missing), missing);
    }

    private static String truncate(String basis) {
        return basis.length() <= MAX_BASIS_LENGTH
                ? basis : basis.substring(0, MAX_BASIS_LENGTH - 3) + "...";
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
