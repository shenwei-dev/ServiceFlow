package com.serviceflow.workorder;

import com.serviceflow.workorder.entity.BusinessNumberEntity;
import com.serviceflow.workorder.mapper.BusinessNumberMapper;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;




@Service
public class BusinessNumberGenerator {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.BASIC_ISO_DATE;

    private final BusinessNumberMapper businessNumberMapper;
    private final Clock clock;

    public BusinessNumberGenerator(BusinessNumberMapper businessNumberMapper, Clock clock) {
        this.businessNumberMapper = businessNumberMapper;
        this.clock = clock;
    }

    public String generate(String prefix, String bizType) {
        String bizDate = LocalDate.now(clock).format(DATE_FORMAT);
        BusinessNumberEntity entity = new BusinessNumberEntity();
        entity.setBizType(bizType);
        entity.setBizDate(bizDate);
        entity.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
        businessNumberMapper.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("业务编号序列未返回自增 ID");
        }
        return prefix + bizDate + String.format("%06d", entity.getId());
    }
}
