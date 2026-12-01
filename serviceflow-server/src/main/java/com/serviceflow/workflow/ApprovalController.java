package com.serviceflow.workflow;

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
public class ApprovalController {

    private final ApprovalService approvalService;

    public ApprovalController(ApprovalService approvalService) {
        this.approvalService = approvalService;
    }

    @GetMapping("/approval-tasks")
    @PreAuthorize("hasAuthority('approval:decide')")
    public List<WorkflowDtos.ApprovalTaskResponse> tasks() {
        return approvalService.listTasks();
    }

    @PostMapping("/approval-tasks/{taskId}/decision")
    @PreAuthorize("hasAuthority('approval:decide')")
    public WorkflowDtos.DecisionResponse decide(@PathVariable String taskId,
                                                @Valid @RequestBody WorkflowDtos.DecisionRequest request) {
        return approvalService.decide(taskId, request);
    }

    @GetMapping("/approvals/{approvalNo}/history")
    @PreAuthorize("hasAuthority('approval:decide')")
    public List<WorkflowDtos.ApprovalHistoryResponse> history(@PathVariable String approvalNo) {
        return approvalService.history(approvalNo);
    }

    @PostMapping("/approval-callbacks/{callbackKey}/retry")
    @PreAuthorize("hasAuthority('approval:decide')")
    public WorkflowDtos.CallbackRetryResponse retry(@PathVariable String callbackKey) {
        return approvalService.retry(callbackKey);
    }
}