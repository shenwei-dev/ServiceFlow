package com.serviceflow.servicerequest;

import com.serviceflow.workorder.WorkOrderDtos;
import com.serviceflow.workorder.WorkOrderService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ServiceRequestController {

    private final ServiceRequestService serviceRequestService;
    private final WorkOrderService workOrderService;

    public ServiceRequestController(ServiceRequestService serviceRequestService,
                                    WorkOrderService workOrderService) {
        this.serviceRequestService = serviceRequestService;
        this.workOrderService = workOrderService;
    }

    @PostMapping("/service-requests")
    @PreAuthorize("hasAuthority('service-request:write')")
    public ServiceRequestDtos.Response create(
            @Valid @RequestBody ServiceRequestDtos.CreateRequest request) {
        return serviceRequestService.create(request);
    }

    @GetMapping("/service-requests/{id}")
    @PreAuthorize("hasAuthority('service-request:write')")
    public ServiceRequestDtos.Response get(@PathVariable Long id) {
        return serviceRequestService.getResponse(id);
    }

    @PostMapping("/service-requests/{id}/confirm")
    @PreAuthorize("hasAuthority('service-request:write')")
    public WorkOrderDtos.Response confirm(
            @PathVariable Long id,
            @Valid @RequestBody ServiceRequestDtos.ConfirmRequest request) {
        return workOrderService.confirm(id, request);
    }
}
