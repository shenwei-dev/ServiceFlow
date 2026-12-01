package com.serviceflow.dispatch;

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
public class DispatchController {

    private final DispatchService dispatchService;

    public DispatchController(DispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    @GetMapping("/work-orders/{id}/engineer-candidates")
    @PreAuthorize("hasAuthority('work-order:dispatch')")
    public List<DispatchDtos.CandidateResponse> candidates(@PathVariable Long id) {
        return dispatchService.candidates(id);
    }

    @PostMapping("/work-orders/{id}/dispatch")
    @PreAuthorize("hasAuthority('work-order:dispatch')")
    public DispatchDtos.DispatchResult dispatch(@PathVariable Long id,
                                                 @Valid @RequestBody DispatchDtos.DispatchRequest request) {
        return dispatchService.dispatch(id, request);
    }

    @PostMapping("/work-orders/{id}/accept")
    @PreAuthorize("hasAuthority('work-order:repair')")
    public DispatchDtos.DispatchResult accept(@PathVariable Long id) {
        return dispatchService.accept(id);
    }

    @PostMapping("/work-orders/{id}/reject-assignment")
    @PreAuthorize("hasAuthority('work-order:repair')")
    public DispatchDtos.DispatchResult reject(@PathVariable Long id,
                                              @Valid @RequestBody DispatchDtos.RejectRequest request) {
        return dispatchService.reject(id, request);
    }

    @PostMapping("/work-orders/{id}/reassign")
    @PreAuthorize("hasAuthority('work-order:dispatch')")
    public DispatchDtos.DispatchResult reassign(@PathVariable Long id,
                                                @Valid @RequestBody DispatchDtos.ReassignRequest request) {
        return dispatchService.reassign(id, request);
    }
}
