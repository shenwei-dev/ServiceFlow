package com.serviceflow;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan({"com.serviceflow.auth.mapper", "com.serviceflow.masterdata.mapper", "com.serviceflow.audit.mapper",
        "com.serviceflow.servicerequest.mapper", "com.serviceflow.workorder.mapper",
        "com.serviceflow.workorder.warranty.mapper", "com.serviceflow.dispatch.mapper",
        "com.serviceflow.sla.mapper", "com.serviceflow.exceptioncase.mapper",
        "com.serviceflow.repair.mapper", "com.serviceflow.parts.mapper",
        "com.serviceflow.quote.mapper", "com.serviceflow.workflow.mapper",
        "com.serviceflow.settlement.mapper", "com.serviceflow.knowledge.mapper",
        "com.serviceflow.aiassist.mapper", "com.serviceflow.evaluation.mapper"})
public class ServiceFlowApplication {

    public static void main(String[] args) {
        SpringApplication.run(ServiceFlowApplication.class, args);
    }
}
