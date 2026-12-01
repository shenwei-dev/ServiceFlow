package com.serviceflow.sla;

import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.shared.api.PageResponse;
import com.serviceflow.workorder.WorkOrderService;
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
public class SlaController {

    private final SlaService slaService;
    private final WorkOrderService workOrderService;
    private final DataScopeResolver dataScope;

    public SlaController(SlaService slaService, WorkOrderService workOrderService,
                         DataScopeResolver dataScope) {
        this.slaService = slaService;
        this.workOrderService = workOrderService;
        this.dataScope = dataScope;
    }

    @GetMapping("/work-orders/{id}/sla")
    @PreAuthorize("hasAuthority('work-order:read')")
    public SlaDtos.SlaResponse sla(@PathVariable Long id) {
        workOrderService.requireInScope(id);
        return slaService.getResponse(id);
    }

    @GetMapping("/work-orders/{id}/sla/events")
    @PreAuthorize("hasAuthority('work-order:read')")
    public PageResponse<SlaDtos.SlaEventResponse> events(
            @PathVariable Long id,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        workOrderService.requireInScope(id);
        return slaService.events(id, page, size);
    }

    @PostMapping("/work-orders/{id}/sla/pause")
    @PreAuthorize("hasAuthority('sla:manage')")
    public SlaDtos.SlaResponse pause(@PathVariable Long id,
                                     @Valid @RequestBody SlaDtos.PauseRequest request) {
        workOrderService.requireInScope(id);
        return slaService.pause(id, request, dataScope.current().username());
    }

    @PostMapping("/work-orders/{id}/sla/resume")
    @PreAuthorize("hasAuthority('sla:manage')")
    public SlaDtos.SlaResponse resume(@PathVariable Long id,
                                      @RequestBody(required = false) SlaDtos.ResumeRequest request) {
        workOrderService.requireInScope(id);
        return slaService.resume(id,
                request == null ? new SlaDtos.ResumeRequest(null) : request,
                dataScope.current().username());
    }

    
    @PostMapping("/sla/scan")
    @PreAuthorize("hasAnyAuthority('admin:config','sla:manage')")
    public SlaDtos.ScanResult scan() {
        return slaService.scan();
    }
}
