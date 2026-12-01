package com.serviceflow.shared.api;

import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;




@Component
public class PageSpec {

    private final int maxSize;

    public PageSpec(@Value("${serviceflow.paging.max-page-size:100}") int maxSize) {
        this.maxSize = maxSize;
    }

    public void validate(int page, int size) {
        if (page < 1 || size < 1 || size > maxSize) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED,
                    "分页参数不合法：page 从 1 开始，size 范围为 1.." + maxSize);
        }
    }

    public int maxSize() {
        return maxSize;
    }
}
