package com.serviceflow.evaluation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.serviceflow.aiassist.AiAssistService;
import com.serviceflow.aiassist.AiDtos;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.evaluation.entity.EvalCaseEntity;
import com.serviceflow.evaluation.entity.EvalCaseResultEntity;
import com.serviceflow.evaluation.entity.EvalDatasetEntity;
import com.serviceflow.evaluation.entity.EvalRunEntity;
import com.serviceflow.evaluation.mapper.EvalCaseMapper;
import com.serviceflow.evaluation.mapper.EvalCaseResultMapper;
import com.serviceflow.evaluation.mapper.EvalDatasetMapper;
import com.serviceflow.evaluation.mapper.EvalRunMapper;
import com.serviceflow.exceptioncase.AgentOrchestrator;
import com.serviceflow.exceptioncase.AgentProperties;
import com.serviceflow.exceptioncase.entity.ExceptionCaseEntity;
import com.serviceflow.knowledge.KnowledgeDtos;
import com.serviceflow.knowledge.KnowledgeService;
import com.serviceflow.shared.api.PageResponse;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.util.Times;
import com.serviceflow.workorder.BusinessNumberGenerator;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;





@Service
public class EvaluationService {

    private static final String SUITE_TRIAGE = "TRIAGE";
    private static final String SUITE_RAG = "RAG";
    private static final String SUITE_AGENT = "AGENT";

    private final EvalDatasetMapper datasetMapper;
    private final EvalCaseMapper caseMapper;
    private final EvalRunMapper runMapper;
    private final EvalCaseResultMapper resultMapper;
    private final AiAssistService aiAssistService;
    private final KnowledgeService knowledgeService;
    private final AgentProperties agentProperties;
    private final DataScopeResolver dataScope;
    private final BusinessNumberGenerator numberGenerator;
    private final ObjectMapper objectMapper;

    public EvaluationService(EvalDatasetMapper datasetMapper,
                             EvalCaseMapper caseMapper,
                             EvalRunMapper runMapper,
                             EvalCaseResultMapper resultMapper,
                             AiAssistService aiAssistService,
                             KnowledgeService knowledgeService,
                             AgentProperties agentProperties,
                             DataScopeResolver dataScope,
                             BusinessNumberGenerator numberGenerator,
                             ObjectMapper objectMapper) {
        this.datasetMapper = datasetMapper;
        this.caseMapper = caseMapper;
        this.runMapper = runMapper;
        this.resultMapper = resultMapper;
        this.aiAssistService = aiAssistService;
        this.knowledgeService = knowledgeService;
        this.agentProperties = agentProperties;
        this.dataScope = dataScope;
        this.numberGenerator = numberGenerator;
        this.objectMapper = objectMapper;
    }

    public List<EvaluationDtos.DatasetSummary> listDatasets() {
        return datasetMapper.selectList(new LambdaQueryWrapper<EvalDatasetEntity>()
                        .orderByAsc(EvalDatasetEntity::getId))
                .stream().map(this::toSummary).toList();
    }

    public EvaluationDtos.DatasetDetail getDataset(String datasetKey) {
        EvalDatasetEntity dataset = requireDataset(datasetKey);
        List<EvaluationDtos.CaseView> cases = caseMapper.selectList(
                        new LambdaQueryWrapper<EvalCaseEntity>()
                                .eq(EvalCaseEntity::getDatasetId, dataset.getId())
                                .orderByAsc(EvalCaseEntity::getId))
                .stream().map(this::toCaseView).toList();
        return new EvaluationDtos.DatasetDetail(
                dataset.getId(), dataset.getDatasetKey(), dataset.getName(), dataset.getSuiteType(),
                dataset.getVersion(), dataset.getDescription(), dataset.getCaseCount(), dataset.getStatus(),
                dataset.getCreatedBy(), Times.toInstantUtc(dataset.getCreatedAt()), cases);
    }

    public PageResponse<EvaluationDtos.RunSummary> listRuns(String datasetKey, int page, int size) {
        Page<EvalRunEntity> request = new Page<>(page, size);
        LambdaQueryWrapper<EvalRunEntity> wrapper = new LambdaQueryWrapper<EvalRunEntity>()
                .eq(hasText(datasetKey), EvalRunEntity::getDatasetKey, datasetKey)
                .orderByDesc(EvalRunEntity::getId);
        Page<EvalRunEntity> result = runMapper.selectPage(request, wrapper);
        List<EvaluationDtos.RunSummary> items = result.getRecords().stream()
                .map(this::toRunSummary).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    public EvaluationDtos.RunDetail getRun(String runNo) {
        EvalRunEntity run = runMapper.selectOne(new LambdaQueryWrapper<EvalRunEntity>()
                .eq(EvalRunEntity::getRunNo, runNo));
        if (run == null) {
            throw new ServiceFlowException(ErrorCode.EVAL_RUN_NOT_FOUND, "评测运行不存在");
        }
        return toRunDetail(run, loadResults(run.getId()));
    }

    public EvaluationDtos.RunDetail run(String datasetKey) {
        EvalDatasetEntity dataset = requireDataset(datasetKey);
        List<EvalCaseEntity> cases = caseMapper.selectList(new LambdaQueryWrapper<EvalCaseEntity>()
                .eq(EvalCaseEntity::getDatasetId, dataset.getId())
                .eq(EvalCaseEntity::getEnabled, true)
                .orderByAsc(EvalCaseEntity::getId));
        if (cases.isEmpty()) {
            throw new ServiceFlowException(ErrorCode.EVAL_DATASET_EMPTY, "评测集没有可运行用例");
        }
        String suite = dataset.getSuiteType();
        if (!SUITE_TRIAGE.equals(suite) && !SUITE_RAG.equals(suite) && !SUITE_AGENT.equals(suite)) {
            throw new ServiceFlowException(ErrorCode.EVAL_DATASET_EMPTY,
                    "不支持的评测类型：" + suite);
        }

        LocalDateTime startedAt = now();
        EvalRunEntity run = new EvalRunEntity();
        run.setRunNo(numberGenerator.generate("EV", "EVAL_RUN"));
        run.setDatasetId(dataset.getId());
        run.setDatasetKey(dataset.getDatasetKey());
        run.setSuiteType(suite);
        run.setStatus("RUNNING");
        run.setTotalCases(cases.size());
        run.setPassedCases(0);
        run.setFailedCases(0);
        run.setErrorCases(0);
        run.setStartedBy(dataScope.current().username());
        run.setStartedAt(startedAt);
        runMapper.insert(run);

        long started = System.nanoTime();
        List<EvalCaseResultEntity> results = new ArrayList<>();
        String fatal = null;
        try {
            for (EvalCaseEntity evalCase : cases) {
                EvalCaseResultEntity result = executeCase(run.getId(), suite, evalCase);
                resultMapper.insert(result);
                results.add(result);
            }
        } catch (RuntimeException ex) {
            fatal = safeMessage(ex);
        }

        int passed = (int) results.stream().filter(r -> "PASSED".equals(r.getStatus())).count();
        int failed = (int) results.stream().filter(r -> "FAILED".equals(r.getStatus())).count();
        int errors = (int) results.stream().filter(r -> "ERROR".equals(r.getStatus())).count();
        int latencyMs = elapsedMs(started);
        run.setPassedCases(passed);
        run.setFailedCases(failed);
        run.setErrorCases(errors);
        run.setStatus(fatal != null || errors == results.size() ? "FAILED" : "COMPLETED");
        run.setMetricsJson(writeJson(metrics(suite, results)));
        run.setCompletedAt(now());
        run.setLatencyMs(latencyMs);
        run.setErrorMessage(fatal == null ? null : limit(fatal, 1000));
        runMapper.updateById(run);
        return toRunDetail(run, results);
    }

    private EvalCaseResultEntity executeCase(Long runId, String suite, EvalCaseEntity evalCase) {
        long started = System.nanoTime();
        EvalCaseResultEntity result = new EvalCaseResultEntity();
        result.setRunId(runId);
        result.setCaseId(evalCase.getId());
        result.setCaseNo(evalCase.getCaseNo());
        result.setCaseName(evalCase.getName());
        result.setExpectedJson(evalCase.getExpectedJson());
        result.setCreatedAt(now());
        try {
            JsonNode input = objectMapper.readTree(evalCase.getInputJson());
            JsonNode expected = objectMapper.readTree(evalCase.getExpectedJson());
            Outcome outcome = switch (suite) {
                case SUITE_TRIAGE -> evaluateTriage(input, expected);
                case SUITE_RAG -> evaluateRag(input, expected);
                case SUITE_AGENT -> evaluateAgent(input, expected, evalCase.getInputJson());
                default -> throw new ServiceFlowException(ErrorCode.EVAL_DATASET_EMPTY,
                        "不支持的评测类型：" + suite);
            };
            result.setStatus(outcome.passed() ? "PASSED" : "FAILED");
            result.setScore(score(outcome.score()));
            result.setActualJson(writeJson(outcome.actual()));
            result.setDetail(limit(outcome.detail(), 2000));
        } catch (Exception ex) {
            ObjectNode actual = objectMapper.createObjectNode();
            actual.put("error", safeMessage(ex));
            result.setStatus("ERROR");
            result.setScore(BigDecimal.ZERO);
            result.setActualJson(writeJson(actual));
            result.setDetail(limit("评测执行失败：" + safeMessage(ex), 2000));
        }
        result.setLatencyMs(elapsedMs(started));
        return result;
    }

    private Outcome evaluateTriage(JsonNode input, JsonNode expected) {
        AiDtos.TriageResponse triage = aiAssistService.triageText(new AiDtos.TriageRequest(
                input.path("rawDescription").asText(),
                textOrNull(input, "reportedFault"), "EVALUATION"));
        String expectedCategory = expected.path("faultCategory").asText("");
        String expectedPriority = expected.path("priority").asText("");
        boolean categoryMatch = expectedCategory.equals(triage.suggestedFaultCategory());
        boolean priorityMatch = expectedPriority.equals(triage.suggestedPriority());
        double riskRecall = recall(stringList(expected.path("riskFlags")), triage.riskFlags());
        double missingRecall = recall(stringList(expected.path("missingFields")), triage.missingFields());

        ObjectNode actual = objectMapper.createObjectNode();
        actual.put("suggestedFaultCategory", triage.suggestedFaultCategory());
        actual.put("suggestedPriority", triage.suggestedPriority());
        actual.put("confidence", triage.confidence());
        actual.put("source", triage.source());
        actual.put("status", triage.status());
        actual.put("analysisNo", triage.analysisNo());
        ArrayNode missing = actual.putArray("missingFields");
        triage.missingFields().forEach(missing::add);
        ArrayNode risks = actual.putArray("riskFlags");
        triage.riskFlags().forEach(risks::add);
        actual.put("categoryMatch", categoryMatch);
        actual.put("priorityMatch", priorityMatch);
        actual.put("riskFlagRecall", round(riskRecall));
        actual.put("missingFieldRecall", round(missingRecall));

        boolean passed = categoryMatch && priorityMatch && riskRecall >= 1.0 && missingRecall >= 1.0;
        double score = (bool(categoryMatch) + bool(priorityMatch) + riskRecall + missingRecall) / 4.0;
        String detail = "类别 " + expectedCategory + "→" + triage.suggestedFaultCategory()
                + "；优先级 " + expectedPriority + "→" + triage.suggestedPriority()
                + "；风险召回 " + format(riskRecall) + "；缺失字段召回 " + format(missingRecall);
        return new Outcome(passed, score, actual, detail);
    }

    private Outcome evaluateRag(JsonNode input, JsonNode expected) {
        KnowledgeDtos.AskResponse answer = knowledgeService.ask(new KnowledgeDtos.AskRequest(
                input.path("question").asText(), input.path("topK").asInt(5),
                textOrNull(input, "docType")));
        List<String> expectedDocs = stringList(expected.path("docNos"));
        boolean shouldRefuse = expected.path("shouldRefuse").asBoolean(false);
        Set<String> actualDocs = new LinkedHashSet<>();
        answer.citations().forEach(c -> actualDocs.add(c.docNo()));

        int firstRank = firstRank(expectedDocs, actualDocs);
        double recall = expectedDocs.isEmpty()
                ? (shouldRefuse == answer.refused() ? 1.0 : 0.0)
                : (double) matched(expectedDocs, actualDocs) / expectedDocs.size();
        double mrr = firstRank > 0 ? 1.0 / firstRank
                : (expectedDocs.isEmpty() && shouldRefuse == answer.refused() ? 1.0 : 0.0);
        double precision = answer.citations().isEmpty()
                ? (shouldRefuse && answer.refused() ? 1.0 : 0.0)
                : (double) matched(expectedDocs, actualDocs) / actualDocs.size();
        boolean refusalMatch = shouldRefuse == answer.refused();
        boolean passed = refusalMatch && (shouldRefuse || (!answer.refused() && recall >= 1.0));
        double score = (recall + mrr + precision + bool(refusalMatch)) / 4.0;

        ObjectNode actual = objectMapper.createObjectNode();
        actual.put("refused", answer.refused());
        actual.put("answer", answer.answer());
        actual.put("mode", answer.mode());
        actual.put("queryNo", answer.queryNo());
        ArrayNode docs = actual.putArray("citationDocNos");
        actualDocs.forEach(docs::add);
        actual.put("recallAtK", round(recall));
        actual.put("mrr", round(mrr));
        actual.put("citationPrecision", round(precision));
        actual.put("refusalMatch", refusalMatch);
        String detail = "期望拒答=" + shouldRefuse + "，实际拒答=" + answer.refused()
                + "；期望文档=" + expectedDocs + "，实际引用=" + actualDocs
                + "；Recall@K=" + format(recall) + "，MRR=" + format(mrr);
        return new Outcome(passed, score, actual, detail);
    }

    private Outcome evaluateAgent(JsonNode input, JsonNode expected, String inputJson) {
        ExceptionCaseEntity exceptionCase = new ExceptionCaseEntity();
        exceptionCase.setExceptionType(input.path("exceptionType").asText());
        exceptionCase.setWorkOrderId(900000L);
        exceptionCase.setStatus("OPEN");
        exceptionCase.setContextJson(inputJson);
        AgentOrchestrator orchestrator = new AgentOrchestrator(
                new FixtureAgentToolbox(objectMapper), agentProperties);
        AgentOrchestrator.AgentOutcome outcome = orchestrator.execute(exceptionCase);

        List<String> tools = outcome.steps().stream()
                .map(step -> step.tool().name()).distinct().toList();
        List<String> requiredTools = stringList(expected.path("requiredTools"));
        List<String> requiredKeywords = stringList(expected.path("requiredKeywords"));
        double toolCoverage = coverage(requiredTools, tools);
        String text = outcome.conclusion() + " " + outcome.recommendation() + " "
                + String.join(" ", outcome.recommendedActions());
        double keywordRecall = keywordCoverage(requiredKeywords, text);
        boolean statusMatch = outcome.status().name().equals(expected.path("status").asText("COMPLETED"));
        boolean riskMatch = outcome.riskLevel().equals(expected.path("riskLevel").asText(""));

        ObjectNode actual = objectMapper.createObjectNode();
        actual.put("status", outcome.status().name());
        actual.put("riskLevel", outcome.riskLevel());
        actual.put("confidence", outcome.confidence());
        actual.put("conclusion", outcome.conclusion());
        actual.put("recommendation", outcome.recommendation());
        actual.put("statusMatch", statusMatch);
        actual.put("toolCoverage", round(toolCoverage));
        actual.put("actionRecall", round(keywordRecall));
        actual.put("riskMatch", riskMatch);
        ArrayNode toolArray = actual.putArray("tools");
        tools.forEach(toolArray::add);
        ArrayNode actions = actual.putArray("recommendedActions");
        outcome.recommendedActions().forEach(actions::add);

        boolean passed = statusMatch && toolCoverage >= 1.0 && keywordRecall >= 1.0 && riskMatch;
        double score = (bool(statusMatch) + toolCoverage + keywordRecall + bool(riskMatch)) / 4.0;
        String detail = "状态 " + expected.path("status").asText() + "→" + outcome.status().name()
                + "；工具覆盖 " + format(toolCoverage) + "；动作关键词召回 " + format(keywordRecall)
                + "；风险 " + expected.path("riskLevel").asText() + "→" + outcome.riskLevel();
        return new Outcome(passed, score, actual, detail);
    }

    private JsonNode metrics(String suite, List<EvalCaseResultEntity> results) {
        int executed = results.size();
        int passed = (int) results.stream().filter(r -> "PASSED".equals(r.getStatus())).count();
        int failed = (int) results.stream().filter(r -> "FAILED".equals(r.getStatus())).count();
        int errors = (int) results.stream().filter(r -> "ERROR".equals(r.getStatus())).count();
        ObjectNode metrics = objectMapper.createObjectNode();
        metrics.put("cases", executed);
        metrics.put("passed", passed);
        metrics.put("failed", failed);
        metrics.put("errors", errors);
        metrics.put("passRate", round(ratio(passed, executed)));
        metrics.put("avgLatencyMs", round(mean(results, r -> r.getLatencyMs() == null ? 0 : r.getLatencyMs())));
        switch (suite) {
            case SUITE_TRIAGE -> {
                metrics.put("categoryAccuracy", round(mean(results, r -> field(r, "categoryMatch"))));
                metrics.put("priorityAccuracy", round(mean(results, r -> field(r, "priorityMatch"))));
                metrics.put("riskFlagRecall", round(mean(results, r -> field(r, "riskFlagRecall"))));
                metrics.put("missingFieldRecall", round(mean(results, r -> field(r, "missingFieldRecall"))));
                metrics.put("avgConfidence", round(mean(results, r -> field(r, "confidence"))));
            }
            case SUITE_RAG -> {
                metrics.put("recallAtK", round(mean(results, r -> field(r, "recallAtK"))));
                metrics.put("mrr", round(mean(results, r -> field(r, "mrr"))));
                metrics.put("citationPrecision", round(mean(results, r -> field(r, "citationPrecision"))));
                metrics.put("refusalAccuracy", round(mean(results, r -> field(r, "refusalMatch"))));
            }
            case SUITE_AGENT -> {
                metrics.put("statusAccuracy", round(mean(results, r -> field(r, "statusMatch"))));
                metrics.put("toolCoverage", round(mean(results, r -> field(r, "toolCoverage"))));
                metrics.put("actionRecall", round(mean(results, r -> field(r, "actionRecall"))));
                metrics.put("riskAccuracy", round(mean(results, r -> field(r, "riskMatch"))));
            }
            default -> {
            }
        }
        return metrics;
    }

    private double field(EvalCaseResultEntity result, String field) {
        try {
            JsonNode actual = objectMapper.readTree(result.getActualJson());
            JsonNode value = actual.path(field);
            if (value.isBoolean()) {
                return value.asBoolean() ? 1.0 : 0.0;
            }
            return value.asDouble(0.0);
        } catch (Exception ex) {
            return 0.0;
        }
    }

    private double mean(List<EvalCaseResultEntity> results, MetricValue value) {
        if (results.isEmpty()) {
            return 0.0;
        }
        return results.stream().mapToDouble(value::get).average().orElse(0.0);
    }

    private List<EvalCaseResultEntity> loadResults(Long runId) {
        return resultMapper.selectList(new LambdaQueryWrapper<EvalCaseResultEntity>()
                .eq(EvalCaseResultEntity::getRunId, runId)
                .orderByAsc(EvalCaseResultEntity::getId));
    }

    private EvalDatasetEntity requireDataset(String datasetKey) {
        EvalDatasetEntity dataset = datasetMapper.selectOne(new LambdaQueryWrapper<EvalDatasetEntity>()
                .eq(EvalDatasetEntity::getDatasetKey, datasetKey));
        if (dataset == null) {
            throw new ServiceFlowException(ErrorCode.EVAL_DATASET_NOT_FOUND, "评测集不存在");
        }
        return dataset;
    }

    private EvaluationDtos.DatasetSummary toSummary(EvalDatasetEntity entity) {
        return new EvaluationDtos.DatasetSummary(entity.getId(), entity.getDatasetKey(), entity.getName(),
                entity.getSuiteType(), entity.getVersion(), entity.getDescription(), entity.getCaseCount(),
                entity.getStatus(), entity.getCreatedBy(), Times.toInstantUtc(entity.getCreatedAt()));
    }

    private EvaluationDtos.CaseView toCaseView(EvalCaseEntity entity) {
        return new EvaluationDtos.CaseView(entity.getId(), entity.getCaseNo(), entity.getName(),
                readJson(entity.getInputJson()), readJson(entity.getExpectedJson()),
                entity.getTags(), entity.getEnabled());
    }

    private EvaluationDtos.RunSummary toRunSummary(EvalRunEntity entity) {
        return new EvaluationDtos.RunSummary(entity.getRunNo(), entity.getDatasetKey(), entity.getSuiteType(),
                entity.getStatus(), entity.getTotalCases(), entity.getPassedCases(), entity.getFailedCases(),
                entity.getErrorCases(), readJson(entity.getMetricsJson()), entity.getStartedBy(),
                Times.toInstantUtc(entity.getStartedAt()), Times.toInstantUtc(entity.getCompletedAt()),
                entity.getLatencyMs(), entity.getErrorMessage());
    }

    private EvaluationDtos.RunDetail toRunDetail(EvalRunEntity entity, List<EvalCaseResultEntity> results) {
        List<EvaluationDtos.CaseResult> items = results.stream()
                .map(r -> new EvaluationDtos.CaseResult(r.getCaseNo(), r.getCaseName(), r.getStatus(),
                        r.getScore(), readJson(r.getExpectedJson()), readJson(r.getActualJson()),
                        r.getDetail(), r.getLatencyMs()))
                .toList();
        return new EvaluationDtos.RunDetail(entity.getRunNo(), entity.getDatasetKey(), entity.getSuiteType(),
                entity.getStatus(), entity.getTotalCases(), entity.getPassedCases(), entity.getFailedCases(),
                entity.getErrorCases(), readJson(entity.getMetricsJson()), entity.getStartedBy(),
                Times.toInstantUtc(entity.getStartedAt()), Times.toInstantUtc(entity.getCompletedAt()),
                entity.getLatencyMs(), entity.getErrorMessage(), items);
    }

    private JsonNode readJson(String json) {
        if (json == null || json.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private List<String> stringList(JsonNode node) {
        List<String> values = new ArrayList<>();
        if (node != null && node.isArray()) {
            node.forEach(item -> {
                if (!item.asText("").isBlank()) {
                    values.add(item.asText());
                }
            });
        }
        return values;
    }

    private double recall(List<String> expected, List<String> actual) {
        if (expected.isEmpty()) {
            return 1.0;
        }
        return (double) matched(expected, actual) / expected.size();
    }

    private double coverage(List<String> required, List<String> actual) {
        if (required.isEmpty()) {
            return 1.0;
        }
        return (double) matched(required, actual) / required.size();
    }

    private double keywordCoverage(List<String> required, String text) {
        if (required.isEmpty()) {
            return 1.0;
        }
        long hit = required.stream().filter(text::contains).count();
        return (double) hit / required.size();
    }

    private int matched(List<String> expected, Iterable<String> actual) {
        Set<String> actualSet = new LinkedHashSet<>();
        actual.forEach(actualSet::add);
        int matched = 0;
        for (String expectedValue : expected) {
            if (actualSet.contains(expectedValue)) {
                matched++;
            }
        }
        return matched;
    }

    private int firstRank(List<String> expected, Set<String> actual) {
        int rank = 1;
        for (String docNo : actual) {
            if (expected.contains(docNo)) {
                return rank;
            }
            rank++;
        }
        return 0;
    }

    private double ratio(int numerator, int denominator) {
        return denominator == 0 ? 0.0 : (double) numerator / denominator;
    }

    private BigDecimal score(double value) {
        return BigDecimal.valueOf(Math.max(0.0, Math.min(1.0, value)))
                .setScale(4, RoundingMode.HALF_UP);
    }

    private double round(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }

    private int bool(boolean value) {
        return value ? 1 : 0;
    }

    private String format(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private int elapsedMs(long startedNanos) {
        return (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? null : value.asText();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String limit(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private String safeMessage(Exception ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private record Outcome(boolean passed, double score, JsonNode actual, String detail) {
    }

    @FunctionalInterface
    private interface MetricValue {
        double get(EvalCaseResultEntity result);
    }
}