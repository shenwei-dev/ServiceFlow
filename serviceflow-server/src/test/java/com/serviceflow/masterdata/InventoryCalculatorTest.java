package com.serviceflow.masterdata;

import com.serviceflow.shared.exception.ServiceFlowException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryCalculatorTest {

    @Test
    void normalAndBoundaryCases() {
        assertThat(InventoryCalculator.available(12, 2)).isEqualTo(10);
        assertThat(InventoryCalculator.available(0, 0)).isZero();
        assertThat(InventoryCalculator.available(1, 1)).isZero();
    }

    @Test
    void negativeOrOverReservedStockIsRejected() {
        assertThatThrownBy(() -> InventoryCalculator.available(-1, 0))
                .isInstanceOf(ServiceFlowException.class);
        assertThatThrownBy(() -> InventoryCalculator.available(5, -1))
                .isInstanceOf(ServiceFlowException.class);
        assertThatThrownBy(() -> InventoryCalculator.available(2, 3))
                .isInstanceOf(ServiceFlowException.class);
    }
}
