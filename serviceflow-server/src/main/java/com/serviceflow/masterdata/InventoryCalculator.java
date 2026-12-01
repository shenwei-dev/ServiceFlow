package com.serviceflow.masterdata;

import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;




public final class InventoryCalculator {

    private InventoryCalculator() {
    }

    public static int available(int onHandStock, int reservedStock) {
        if (onHandStock < 0 || reservedStock < 0 || reservedStock > onHandStock) {
            throw new ServiceFlowException(ErrorCode.INTERNAL_ERROR, "库存数据不一致");
        }
        return onHandStock - reservedStock;
    }
}
