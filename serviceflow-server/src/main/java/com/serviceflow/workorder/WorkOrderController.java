package com.serviceflow.workorder;

import com.serviceflow.shared.api.PageResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class WorkOrderController {

    private final WorkOrderService workOrderService;

    public WorkOrderController(WorkOrderService workOrderService) {
        this.workOrderService = workOrderService;
    }

    @GetMapping("/work-orders")
    @PreAuthorize("hasAuthority('work-order:read')")
    public PageResponse<WorkOrderDtos.Response> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) Long customerProductId) {
        return workOrderService.list(page, size, status, priority, region, customerProductId);
    }

    @GetMapping("/work-orders/{id}")
    @PreAuthorize("hasAuthority('work-order:read')")
    public WorkOrderDtos.Response get(@PathVariable Long id) {
        return workOrderService.getResponse(id);
    }

    @GetMapping("/work-orders/{id}/timeline")
    @PreAuthorize("hasAuthority('work-order:read')")
    public PageResponse<WorkOrderDtos.TimelineEntry> timeline(
            @PathVariable Long id,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return workOrderService.timeline(id, page, size);
    }

    @PostMapping("/work-orders/{id}/cancel")
    @PreAuthorize("hasAuthority('work-order:cancel')")
    public WorkOrderDtos.Response cancel(@PathVariable Long id,
                                         @Valid @RequestBody WorkOrderDtos.CancelRequest request) {
        return workOrderService.cancel(id, request);
    }
}
