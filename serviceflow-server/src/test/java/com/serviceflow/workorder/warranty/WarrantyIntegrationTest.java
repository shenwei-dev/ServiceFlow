package com.serviceflow.workorder.warranty;

import com.serviceflow.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class WarrantyIntegrationTest extends AbstractIntegrationTest {

    private static final LocalDate REFERENCE_DATE = LocalDate.of(2026, 11, 30);

    @Autowired
    private WarrantyService warrantyService;

    @Test
    void realSeedDataProducesDeterministicWarrantyDecisions() {
        assertThat(warrantyService.evaluate(4001L, "PRINT_QUALITY", REFERENCE_DATE).status())
                .isEqualTo(WarrantyStatus.IN_WARRANTY);          
        assertThat(warrantyService.evaluate(4009L, "PRINT_QUALITY", REFERENCE_DATE).status())
                .isEqualTo(WarrantyStatus.OUT_OF_WARRANTY);      
        assertThat(warrantyService.evaluate(4012L, "PRINT_QUALITY", REFERENCE_DATE).status())
                .isEqualTo(WarrantyStatus.IN_WARRANTY);          
        assertThat(warrantyService.evaluate(4003L, "PRINT_QUALITY", REFERENCE_DATE).status())
                .isEqualTo(WarrantyStatus.IN_WARRANTY);          
        assertThat(warrantyService.evaluate(4005L, "PRINT_QUALITY", REFERENCE_DATE).status())
                .isEqualTo(WarrantyStatus.OUT_OF_WARRANTY);      
    }

    @Test
    void policyExclusionAndMissingInformationAreHandled() {
        WarrantyEvaluation excluded =
                warrantyService.evaluate(4012L, "MECHANICAL_DAMAGE", REFERENCE_DATE);
        assertThat(excluded.status()).isEqualTo(WarrantyStatus.OUT_OF_WARRANTY);
        assertThat(excluded.basis()).contains("政策排除项");

        WarrantyEvaluation unknown = warrantyService.evaluate(999999L, "PRINT_QUALITY", REFERENCE_DATE);
        assertThat(unknown.status()).isEqualTo(WarrantyStatus.UNKNOWN);
        assertThat(unknown.missingInformation()).contains("customerProduct");
    }

    @Test
    void everyDecisionHasAnExplainableBasis() {
        for (Long productId : new Long[]{4001L, 4009L, 4012L, 4003L, 4005L}) {
            WarrantyEvaluation evaluation =
                    warrantyService.evaluate(productId, "PRINT_QUALITY", REFERENCE_DATE);
            assertThat(evaluation.basis()).isNotBlank();
            assertThat(evaluation.basis().length()).isLessThanOrEqualTo(500);
        }
    }
}
