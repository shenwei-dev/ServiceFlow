package com.serviceflow.sla;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class SlaSchedulerConfig {

    
    @Bean
    @ConditionalOnProperty(name = "serviceflow.sla.scheduler-enabled",
            havingValue = "true", matchIfMissing = true)
    public SlaScheduledTask slaScheduledTask(SlaService slaService) {
        return new SlaScheduledTask(slaService);
    }
}
