package com.serviceflow.repair;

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

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class RepairController {

    private final RepairService repairService;
    private final WorkOrderService workOrderService;

    public RepairController(RepairService repairService, WorkOrderService workOrderService) {
        this.repairService = repairService;
        this.workOrderService = workOrderService;
    }

    @PostMapping("/work-orders/{id}/diagnosis")
    @PreAuthorize("hasAuthority('work-order:repair')")
    public RepairDtos.RepairRecordResponse diagnosis(@PathVariable Long id,
                                                     @Valid @RequestBody RepairDtos.DiagnosisRequest request) {
        return repairService.startDiagnosis(id, request);
    }

    @PostMapping("/work-orders/{id}/repair-record")
    @PreAuthorize("hasAuthority('work-order:repair')")
    public RepairDtos.RepairRecordResponse saveRepairRecord(@PathVariable Long id,
                                                            @Valid @RequestBody RepairDtos.RepairRecordRequest request) {
        return repairService.saveRepairRecord(id, request);
    }

    @PostMapping("/work-orders/{id}/start-repair")
    @PreAuthorize("hasAuthority('work-order:repair')")
    public WorkOrderDtos.Response startRepair(@PathVariable Long id) {
        return workOrderService.toResponse(repairService.startRepair(id));
    }

    @PostMapping("/work-orders/{id}/submit-acceptance")
    @PreAuthorize("hasAuthority('work-order:repair')")
    public WorkOrderDtos.Response submitAcceptance(@PathVariable Long id) {
        return workOrderService.toResponse(repairService.submitAcceptance(id));
    }

    @GetMapping("/work-orders/{id}/repair-record")
    @PreAuthorize("hasAuthority('work-order:read')")
    public RepairDtos.RepairRecordResponse record(@PathVariable Long id) {
        return repairService.record(id);
    }

    @GetMapping("/work-orders/{id}/acceptances")
    @PreAuthorize("hasAuthority('work-order:read')")
    public List<RepairDtos.AcceptanceResponse> acceptances(@PathVariable Long id) {
        return repairService.acceptances(id);
    }

    @PostMapping("/work-orders/{id}/acceptances")
    @PreAuthorize("hasAuthority('work-order:accept')")
    public RepairDtos.AcceptanceResponse acceptance(@PathVariable Long id,
                                                    @Valid @RequestBody RepairDtos.AcceptanceRequest request) {
        return repairService.acceptance(id, request);
    }
}