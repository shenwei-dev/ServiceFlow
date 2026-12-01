package com.serviceflow.sla;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;


public class SlaScheduledTask {

    private static final Logger log = LoggerFactory.getLogger(SlaScheduledTask.class);

    private final SlaService slaService;

    public SlaScheduledTask(SlaService slaService) {
        this.slaService = slaService;
    }

    @Scheduled(fixedDelayString = "${serviceflow.sla.scan-interval-ms:60000}")
    public void scan() {
        try {
            SlaDtos.ScanResult result = slaService.scan();
            if (result.responseBreached() > 0 || result.resolutionBreached() > 0
                    || result.escalations() > 0) {
                log.info("SLA 扫描: scanned={} responseBreached={} resolutionBreached={} escalations={}",
                        result.scanned(), result.responseBreached(),
                        result.resolutionBreached(), result.escalations());
            }
        } catch (RuntimeException ex) {
            log.warn("SLA 定时扫描失败: {}", ex.getMessage());
        }
    }
}
