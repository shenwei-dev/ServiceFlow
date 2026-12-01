package com.serviceflow.settlement;

import com.serviceflow.workorder.WorkOrderDtos;
import com.serviceflow.workorder.WorkOrderService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class SettlementController {

    private final SettlementService settlementService;
    private final CloseService closeService;
    private final WorkOrderService workOrderService;

    public SettlementController(SettlementService settlementService, CloseService closeService,
                                WorkOrderService workOrderService) {
        this.settlementService = settlementService;
        this.closeService = closeService;
        this.workOrderService = workOrderService;
    }

    @PostMapping("/work-orders/{id}/settlement")
    @PreAuthorize("hasAuthority('settlement:run')")
    public SettlementDtos.SettlementResponse settle(@PathVariable Long id,
                                                    @RequestBody(required = false) SettlementDtos.SettlementRequest request) {
        return settlementService.settle(id,
                request == null ? new SettlementDtos.SettlementRequest(null) : request);
    }

    @GetMapping("/work-orders/{id}/settlement")
    @PreAuthorize("hasAuthority('work-order:read')")
    public SettlementDtos.SettlementResponse settlement(@PathVariable Long id) {
        return settlementService.get(id);
    }

    @PostMapping("/work-orders/{id}/close")
    @PreAuthorize("hasAuthority('work-order:close')")
    public WorkOrderDtos.Response close(@PathVariable Long id) {
        return workOrderService.toResponse(closeService.close(id));
    }
}