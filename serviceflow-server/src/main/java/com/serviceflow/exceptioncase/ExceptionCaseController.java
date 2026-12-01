package com.serviceflow.exceptioncase;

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

import java.util.List;


@RestController
@RequestMapping("/api/v1")
public class ExceptionCaseController {

    private final ExceptionCaseService exceptionCaseService;

    public ExceptionCaseController(ExceptionCaseService exceptionCaseService) {
        this.exceptionCaseService = exceptionCaseService;
    }

    @GetMapping("/exceptions")
    @PreAuthorize("hasAuthority('work-order:read')")
    public PageResponse<AgentDtos.ExceptionCaseRow> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) Long workOrderId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String exceptionType) {
        return exceptionCaseService.list(page, size, workOrderId, status, exceptionType);
    }

    @GetMapping("/exceptions/{id}")
    @PreAuthorize("hasAuthority('work-order:read')")
    public AgentDtos.ExceptionCaseDetail detail(@PathVariable Long id) {
        return exceptionCaseService.detail(id);
    }

    @GetMapping("/exceptions/{id}/agent-runs")
    @PreAuthorize("hasAuthority('work-order:read')")
    public List<AgentDtos.AgentRunResponse> runs(@PathVariable Long id) {
        return exceptionCaseService.runs(id);
    }

    @PostMapping("/exceptions/{id}/agent-runs")
    @PreAuthorize("hasAuthority('agent:run')")
    public AgentDtos.AgentRunResponse run(@PathVariable Long id) {
        return exceptionCaseService.runAgent(id);
    }

    @PostMapping("/exceptions/{id}/acknowledge")
    @PreAuthorize("hasAuthority('exception:manage')")
    public AgentDtos.ExceptionCaseDetail acknowledge(@PathVariable Long id) {
        return exceptionCaseService.acknowledge(id);
    }

    @PostMapping("/exceptions/{id}/close")
    @PreAuthorize("hasAuthority('exception:manage')")
    public AgentDtos.ExceptionCaseDetail close(@PathVariable Long id,
                                               @Valid @RequestBody AgentDtos.CloseRequest request) {
        return exceptionCaseService.close(id, request);
    }
}