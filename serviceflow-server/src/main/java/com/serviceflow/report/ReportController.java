package com.serviceflow.report;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/dashboard")
    @PreAuthorize("hasAuthority('work-order:read')")
    public ReportDtos.DashboardResponse dashboard(@RequestParam(defaultValue = "7") int days) {
        return reportService.dashboard(days);
    }

    @GetMapping("/ai-quality")
    @PreAuthorize("hasAuthority('evaluation:run')")
    public ReportDtos.AiQualityResponse aiQuality() {
        return reportService.aiQuality();
    }
}