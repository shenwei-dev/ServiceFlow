package com.serviceflow.evaluation;

import com.serviceflow.shared.api.PageResponse;
import com.serviceflow.shared.api.PageSpec;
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
@RequestMapping("/api/v1/evaluations")
public class EvaluationController {

    private final EvaluationService evaluationService;
    private final PageSpec pageSpec;

    public EvaluationController(EvaluationService evaluationService, PageSpec pageSpec) {
        this.evaluationService = evaluationService;
        this.pageSpec = pageSpec;
    }

    @GetMapping("/datasets")
    @PreAuthorize("hasAuthority('evaluation:run')")
    public List<EvaluationDtos.DatasetSummary> datasets() {
        return evaluationService.listDatasets();
    }

    @GetMapping("/datasets/{datasetKey}")
    @PreAuthorize("hasAuthority('evaluation:run')")
    public EvaluationDtos.DatasetDetail dataset(@PathVariable String datasetKey) {
        return evaluationService.getDataset(datasetKey);
    }

    @PostMapping("/runs")
    @PreAuthorize("hasAuthority('evaluation:run')")
    public EvaluationDtos.RunDetail run(@Valid @RequestBody EvaluationDtos.RunRequest request) {
        return evaluationService.run(request.datasetKey());
    }

    @GetMapping("/runs")
    @PreAuthorize("hasAuthority('evaluation:run')")
    public PageResponse<EvaluationDtos.RunSummary> runs(
            @RequestParam(required = false) String datasetKey,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        pageSpec.validate(page, size);
        return evaluationService.listRuns(datasetKey, page, size);
    }

    @GetMapping("/runs/{runNo}")
    @PreAuthorize("hasAuthority('evaluation:run')")
    public EvaluationDtos.RunDetail runDetail(@PathVariable String runNo) {
        return evaluationService.getRun(runNo);
    }
}