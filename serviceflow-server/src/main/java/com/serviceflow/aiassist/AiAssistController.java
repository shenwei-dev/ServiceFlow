package com.serviceflow.aiassist;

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
@RequestMapping("/api/v1/ai")
public class AiAssistController {

    private final AiAssistService aiAssistService;

    public AiAssistController(AiAssistService aiAssistService) {
        this.aiAssistService = aiAssistService;
    }

    @PostMapping("/triage")
    @PreAuthorize("hasAuthority('service-request:write')")
    public AiDtos.TriageResponse triage(@Valid @RequestBody AiDtos.TriageRequest request) {
        return aiAssistService.triageText(request);
    }

    @PostMapping("/service-requests/{id}/triage")
    @PreAuthorize("hasAuthority('service-request:write')")
    public AiDtos.TriageResponse triageRequest(@PathVariable Long id) {
        return aiAssistService.triageRequest(id);
    }

    @PostMapping("/work-orders/{id}/summary")
    @PreAuthorize("hasAuthority('work-order:read')")
    public AiDtos.SummaryResponse summary(@PathVariable Long id) {
        return aiAssistService.summarizeWorkOrder(id);
    }

    @PostMapping("/work-orders/{id}/customer-reply")
    @PreAuthorize("hasAuthority('work-order:read')")
    public AiDtos.CustomerReplyResponse customerReply(@PathVariable Long id) {
        return aiAssistService.customerReply(id);
    }

    @GetMapping("/analyses")
    @PreAuthorize("hasAnyAuthority('service-request:write', 'approval:decide')")
    public PageResponse<AiDtos.AnalysisResponse> analyses(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Long workOrderId,
            @RequestParam(required = false) Long serviceRequestId) {
        return aiAssistService.analyses(page, size, type, workOrderId, serviceRequestId);
    }
}