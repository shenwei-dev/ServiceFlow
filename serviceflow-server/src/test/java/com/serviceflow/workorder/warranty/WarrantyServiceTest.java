package com.serviceflow.workorder.warranty;

import com.serviceflow.masterdata.entity.CustomerProductEntity;
import com.serviceflow.masterdata.entity.ProductModelEntity;
import com.serviceflow.masterdata.mapper.CustomerProductMapper;
import com.serviceflow.masterdata.mapper.ProductModelMapper;
import com.serviceflow.workorder.warranty.mapper.ServiceContractMapper;
import com.serviceflow.workorder.warranty.mapper.WarrantyExclusionMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WarrantyServiceTest {

    private static final LocalDate REF = LocalDate.of(2026, 11, 30);

    @Test
    void missingProductReturnsUnknown() {
        WarrantyEvaluation result = service(null, model(), 0, 0)
                .evaluate(999L, "PRINT_QUALITY", REF);
        assertThat(result.status()).isEqualTo(WarrantyStatus.UNKNOWN);
        assertThat(result.missingInformation()).contains("customerProduct");
    }

    @Test
    void missingRequiredInformationNeverDefaultsToFreeOrPaid() {
        ProductModelEntity modelWithoutDefault = model();
        modelWithoutDefault.setDefaultWarrantyMonths(null);
        WarrantyEvaluation result = service(
                product(null, null, null, null, " "), modelWithoutDefault, 0, 0)
                .evaluate(4001L, null, REF);
        assertThat(result.status()).isEqualTo(WarrantyStatus.UNKNOWN);
        assertThat(result.missingInformation()).contains(
                "serialNo", "purchaseDate", "deliveryDate", "faultCategory", "warrantyMonths");
    }

    @Test
    void standardWarrantyNormalAndBoundaryCases() {
        var product = product(LocalDate.of(2024, 1, 15), LocalDate.of(2024, 1, 20),
                24, null, "SN-TEST-001");
        assertThat(service(product, model(), 0, 0)
                .evaluate(4001L, "PRINT_QUALITY", LocalDate.of(2025, 6, 1)).status())
                .isEqualTo(WarrantyStatus.IN_WARRANTY);
        assertThat(service(product, model(), 0, 0)
                .evaluate(4001L, "PRINT_QUALITY", LocalDate.of(2026, 1, 20)).status())
                .isEqualTo(WarrantyStatus.IN_WARRANTY);
        assertThat(service(product, model(), 0, 0)
                .evaluate(4001L, "PRINT_QUALITY", REF).status())
                .isEqualTo(WarrantyStatus.OUT_OF_WARRANTY);
    }

    @Test
    void extendedWarrantyAndServiceContractCoverOutOfStandardPeriod() {
        var extended = product(LocalDate.of(2024, 1, 15), LocalDate.of(2024, 1, 20),
                24, LocalDate.of(2027, 6, 30), "SN-TEST-001");
        assertThat(service(extended, model(), 0, 0)
                .evaluate(4001L, "PRINT_QUALITY", REF).status())
                .isEqualTo(WarrantyStatus.IN_WARRANTY);

        var plain = product(LocalDate.of(2024, 1, 15), LocalDate.of(2024, 1, 20),
                24, null, "SN-TEST-001");
        WarrantyEvaluation byContract = service(plain, model(), 0, 1)
                .evaluate(4001L, "PRINT_QUALITY", REF);
        assertThat(byContract.status()).isEqualTo(WarrantyStatus.IN_WARRANTY);
        assertThat(byContract.basis()).contains("特殊服务合同");
    }

    @Test
    void policyExclusionOverridesCoverage() {
        var product = product(LocalDate.of(2025, 1, 7), LocalDate.of(2025, 1, 12),
                24, null, "SN-TEST-001");
        assertThat(service(product, model(), 0, 0)
                .evaluate(4001L, "PRINT_QUALITY", REF).status())
                .isEqualTo(WarrantyStatus.IN_WARRANTY);
        WarrantyEvaluation excluded = service(product, model(), 1, 0)
                .evaluate(4001L, "MECHANICAL_DAMAGE", REF);
        assertThat(excluded.status()).isEqualTo(WarrantyStatus.OUT_OF_WARRANTY);
        assertThat(excluded.basis()).contains("政策排除项");
    }

    @Test
    void referenceDateBeforeWarrantyStartIsUnknown() {
        var product = product(LocalDate.of(2027, 1, 15), LocalDate.of(2027, 1, 20),
                24, null, "SN-TEST-001");
        assertThat(service(product, model(), 0, 0)
                .evaluate(4001L, "PRINT_QUALITY", REF).status())
                .isEqualTo(WarrantyStatus.UNKNOWN);
    }

    private static WarrantyService service(CustomerProductEntity product, ProductModelEntity model,
                                           long exclusionCount, long contractCount) {
        CustomerProductMapper customerProductMapper = mock(CustomerProductMapper.class);
        ProductModelMapper productModelMapper = mock(ProductModelMapper.class);
        WarrantyExclusionMapper exclusionMapper = mock(WarrantyExclusionMapper.class);
        ServiceContractMapper contractMapper = mock(ServiceContractMapper.class);
        when(customerProductMapper.selectById(any())).thenReturn(product);
        when(productModelMapper.selectById(any())).thenReturn(model);
        when(exclusionMapper.selectCount(any())).thenReturn(exclusionCount);
        when(contractMapper.selectCount(any())).thenReturn(contractCount);
        return new WarrantyService(customerProductMapper, productModelMapper,
                exclusionMapper, contractMapper);
    }

    private static CustomerProductEntity product(LocalDate purchase, LocalDate delivery,
                                                 Integer warrantyMonths,
                                                 LocalDate extendedEnd, String serialNo) {
        CustomerProductEntity entity = new CustomerProductEntity();
        entity.setId(4001L);
        entity.setProductModelId(3001L);
        entity.setSerialNo(serialNo);
        entity.setPurchaseDate(purchase);
        entity.setDeliveryDate(delivery);
        entity.setWarrantyMonths(warrantyMonths);
        entity.setExtendedWarrantyEnd(extendedEnd);
        return entity;
    }

    private static ProductModelEntity model() {
        ProductModelEntity entity = new ProductModelEntity();
        entity.setId(3001L);
        entity.setCategory("PRINTER");
        entity.setDefaultWarrantyMonths(24);
        return entity;
    }
}
