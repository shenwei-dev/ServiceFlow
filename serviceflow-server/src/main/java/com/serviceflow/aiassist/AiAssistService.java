package com.serviceflow.aiassist;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.aiassist.entity.AiAnalysisEntity;
import com.serviceflow.aiassist.mapper.AiAnalysisMapper;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.knowledge.KnowledgeAiProperties;
import com.serviceflow.knowledge.KnowledgeDtos;
import com.serviceflow.knowledge.KnowledgeService;
import com.serviceflow.parts.entity.PartReservationEntity;
import com.serviceflow.parts.mapper.PartReservationMapper;
import com.serviceflow.quote.entity.QuoteEntity;
import com.serviceflow.quote.mapper.QuoteMapper;
import com.serviceflow.repair.WorkOrderLifecycleService;
import com.serviceflow.repair.entity.AcceptanceEntity;
import com.serviceflow.repair.entity.RepairRecordEntity;
import com.serviceflow.repair.mapper.AcceptanceMapper;
import com.serviceflow.repair.mapper.RepairRecordMapper;
import com.serviceflow.servicerequest.ServiceRequestDtos;
import com.serviceflow.servicerequest.ServiceRequestEnums;
import com.serviceflow.servicerequest.ServiceRequestService;
import com.serviceflow.shared.api.PageResponse;
import com.serviceflow.shared.api.PageSpec;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.util.Times;
import com.serviceflow.workorder.BusinessNumberGenerator;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Service
public class AiAssistService {

    private static final Logger log = LoggerFactory.getLogger(AiAssistService.class);
    private static final int MAX_TEXT = 2000;

    private final AiAnalysisMapper analysisMapper;
    private final ServiceRequestService serviceRequestService;
    private final WorkOrderLifecycleService lifecycle;
    private final RepairRecordMapper repairRecordMapper;
    private final PartReservationMapper reservationMapper;
    private final QuoteMapper quoteMapper;
    private final AcceptanceMapper acceptanceMapper;
    private final KnowledgeService knowledgeService;
    private final DataScopeResolver dataScope;
    private final BusinessNumberGenerator numberGenerator;
    private final ObjectMapper objectMapper;
    private final KnowledgeAiProperties aiProperties;
    private final AiRuleEngine ruleEngine;
    private final PageSpec pageSpec;
    private final ObjectProvider<ChatClient> chatClientProvider;

    public AiAssistService(AiAnalysisMapper analysisMapper,
                           ServiceRequestService serviceRequestService,
                           WorkOrderLifecycleService lifecycle,
                           RepairRecordMapper repairRecordMapper,
                           PartReservationMapper reservationMapper,
                           QuoteMapper quoteMapper,
                           AcceptanceMapper acceptanceMapper,
                           KnowledgeService knowledgeService,
                           DataScopeResolver dataScope,
                           BusinessNumberGenerator numberGenerator,
                           ObjectMapper objectMapper,
                           KnowledgeAiProperties aiProperties,
                           AiRuleEngine ruleEngine,
                           PageSpec pageSpec,
                           ObjectProvider<ChatClient> chatClientProvider) {
        this.analysisMapper = analysisMapper;
        this.serviceRequestService = serviceRequestService;
        this.lifecycle = lifecycle;
        this.repairRecordMapper = repairRecordMapper;
        this.reservationMapper = reservationMapper;
        this.quoteMapper = quoteMapper;
        this.acceptanceMapper = acceptanceMapper;
        this.knowledgeService = knowledgeService;
        this.dataScope = dataScope;
        this.numberGenerator = numberGenerator;
        this.objectMapper = objectMapper;
        this.aiProperties = aiProperties;
        this.ruleEngine = ruleEngine;
        this.pageSpec = pageSpec;
        this.chatClientProvider = chatClientProvider;
    }

    public AiDtos.TriageResponse triageText(AiDtos.TriageRequest request) {
        return triage(null, request.rawDescription(), request.reportedFault(), false, null);
    }

    public AiDtos.TriageResponse triageRequest(Long serviceRequestId) {
        ServiceRequestDtos.Response request = serviceRequestService.getResponse(serviceRequestId);
        String text = request.rawDescription() + " " + request.reportedFault();
        return triage(serviceRequestId, text, request.reportedFault(),
                request.customerProductId() != null, request.contactPhone());
    }

    public AiDtos.SummaryResponse summarizeWorkOrder(Long workOrderId) {
        long started = System.nanoTime();
        WorkOrderEntity workOrder = lifecycle.requireInScope(workOrderId);
        RepairRecordEntity record = latestRepairRecord(workOrderId);
        List<PartReservationEntity> parts = reservationMapper.selectList(
                new LambdaQueryWrapper<PartReservationEntity>()
                        .eq(PartReservationEntity::getWorkOrderId, workOrderId)
                        .orderByAsc(PartReservationEntity::getId));
        List<QuoteEntity> quotes = quoteMapper.selectList(
                new LambdaQueryWrapper<QuoteEntity>()
                        .eq(QuoteEntity::getWorkOrderId, workOrderId)
                        .orderByAsc(QuoteEntity::getVersion));
        List<AcceptanceEntity> acceptances = acceptanceMapper.selectList(
                new LambdaQueryWrapper<AcceptanceEntity>()
                        .eq(AcceptanceEntity::getWorkOrderId, workOrderId)
                        .orderByAsc(AcceptanceEntity::getAttemptNo));
        AiRuleEngine.SummaryResult rule = ruleEngine.summarize(
                workOrder, record, parts, quotes, acceptances);

        String source = "RULE";
        String status = "SUCCESS";
        String model = "rule-summary-v1";
        String summary = rule.summary();
        String error = null;
        boolean aiEnabled = aiProperties.isEnabled();
        if (aiEnabled) {
            String system = "你是售后维修总结助手。只能依据给定事实写一段 150-300 字中文总结，"
                    + "不要添加事实、原因、金额或承诺；信息不足时明确说明。";
            String user = "工单事实：\n" + String.join("\n", rule.keyFindings());
            LlmResult generated = llm(system, user);
            if (generated == null) {
                status = "FALLBACK";
                error = "AI 不可用，已回退规则总结";
            } else {
                summary = generated.text();
                source = "LLM";
                model = generated.model();
            }
        }
        List<AiDtos.KnowledgeRef> refs = knowledgeRefs(workOrder.getFaultDescription()
                + " " + (record == null ? "" : nullToEmpty(record.getCauseNote())));
        int latencyMs = elapsedMs(started);
        String analysisNo = numberGenerator.generate("AI", "AI_ANALYSIS");
        AiDtos.SummaryResponse response = new AiDtos.SummaryResponse(
                analysisNo, workOrderId, source, status, aiEnabled, summary,
                rule.keyFindings(), rule.pendingActions(), rule.riskFlags(),
                refs, latencyMs, model);
        persist(analysisNo, "WORK_ORDER_SUMMARY", null, workOrderId,
                workOrder.getWorkOrderNo() + "|" + workOrder.getStatus(),
                source, status, model, null, summary, null, null,
                List.of(), rule.riskFlags(), refs, null, response, latencyMs, error);
        return response;
    }

    public AiDtos.CustomerReplyResponse customerReply(Long workOrderId) {
        long started = System.nanoTime();
        WorkOrderEntity workOrder = lifecycle.requireInScope(workOrderId);
        QuoteEntity latestQuote = latestQuote(workOrderId);
        String reply = ruleEngine.customerReply(workOrder, latestQuote);
        String source = "RULE";
        String status = "SUCCESS";
        String model = "rule-reply-v1";
        String error = null;
        boolean aiEnabled = aiProperties.isEnabled();
        if (aiEnabled) {
            String system = "你是售后客服助手。只能依据给定工单事实写一条中文客户回复草稿，"
                    + "不得承诺未确定的时限、费用或结果，不得编造事实。";
            String user = "工单号：" + workOrder.getWorkOrderNo()
                    + "\n状态：" + workOrder.getStatus()
                    + "\n保修状态：" + workOrder.getWarrantyStatus()
                    + "\n规则草稿：" + reply;
            LlmResult generated = llm(system, user);
            if (generated == null) {
                status = "FALLBACK";
                error = "AI 不可用，已回退规则草稿";
            } else {
                reply = generated.text();
                source = "LLM";
                model = generated.model();
            }
        }
        List<AiDtos.KnowledgeRef> refs = knowledgeRefs(
                workOrder.getFaultDescription() + " " + workOrder.getWarrantyStatus());
        int latencyMs = elapsedMs(started);
        String analysisNo = numberGenerator.generate("AI", "AI_ANALYSIS");
        AiDtos.CustomerReplyResponse response = new AiDtos.CustomerReplyResponse(
                analysisNo, workOrderId, source, status, aiEnabled, reply, true,
                refs, latencyMs, model);
        persist(analysisNo, "CUSTOMER_REPLY", null, workOrderId,
                workOrder.getWorkOrderNo() + "|" + workOrder.getStatus(),
                source, status, model, null, null, null, null,
                List.of(), List.of(), refs, reply, response, latencyMs, error);
        return response;
    }

    public PageResponse<AiDtos.AnalysisResponse> analyses(int page, int size, String type,
                                                          Long workOrderId, Long serviceRequestId) {
        pageSpec.validate(page, size);
        if (workOrderId != null) {
            lifecycle.requireInScope(workOrderId);
        }
        if (serviceRequestId != null) {
            serviceRequestService.getResponse(serviceRequestId);
        }
        LambdaQueryWrapper<AiAnalysisEntity> wrapper = new LambdaQueryWrapper<>();
        if (hasText(type)) {
            wrapper.eq(AiAnalysisEntity::getAnalysisType, type.trim().toUpperCase());
        }
        if (workOrderId != null) {
            wrapper.eq(AiAnalysisEntity::getWorkOrderId, workOrderId);
        }
        if (serviceRequestId != null) {
            wrapper.eq(AiAnalysisEntity::getServiceRequestId, serviceRequestId);
        }
        wrapper.orderByDesc(AiAnalysisEntity::getId);
        var result = analysisMapper.selectPage(new Page<>(page, size), wrapper);
        List<AiDtos.AnalysisResponse> items = result.getRecords().stream()
                .map(item -> new AiDtos.AnalysisResponse(
                        item.getId(), item.getAnalysisNo(), item.getAnalysisType(),
                        item.getServiceRequestId(), item.getWorkOrderId(), item.getSource(),
                        item.getStatus(), item.getModel(), item.getConfidence(), item.getSummary(),
                        item.getLatencyMs(), item.getCreatedBy(),
                        Times.toInstantUtc(item.getCreatedAt())))
                .toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    private AiDtos.TriageResponse triage(Long serviceRequestId, String rawDescription,
                                         String reportedFault, boolean hasProduct,
                                         String contactPhone) {
        long started = System.nanoTime();
        String text = safe(rawDescription) + " " + safe(reportedFault);
        AiRuleEngine.TriageResult rule = ruleEngine.triage(
                rawDescription, reportedFault, hasProduct, contactPhone);
        String category = rule.faultCategory();
        String priority = rule.priority();
        BigDecimal confidence = rule.confidence();
        String explanation = rule.explanation();
        String source = "RULE";
        String status = "SUCCESS";
        String model = "rule-triage-v1";
        String error = null;
        boolean aiEnabled = aiProperties.isEnabled();
        if (aiEnabled) {
            String system = "你是售后受理助手。只输出一个 JSON 对象，不要 Markdown。字段："
                    + "category（PRINT_QUALITY/PAPER_JAM/POWER_FAILURE/SCAN_FAILURE/"
                    + "NETWORK_FAILURE/MECHANICAL_DAMAGE/CONSUMABLE/OTHER）、"
                    + "priority（P1/P2/P3/P4）、confidence（0-1）、reason（简短中文）。"
                    + "只能依据描述判断，不确定用 OTHER/P3，不得编造。";
            String user = "用户描述：" + truncate(text, MAX_TEXT)
                    + "\n规则初判：category=" + rule.faultCategory()
                    + ", priority=" + rule.priority()
                    + "\n请只返回 JSON。";
            LlmResult generated = llm(system, user);
            if (generated == null) {
                status = "FALLBACK";
                error = "AI 不可用，已回退规则受理建议";
            } else {
                try {
                    JsonNode json = objectMapper.readTree(stripCodeFence(generated.text()));
                    String llmCategory = ServiceRequestEnums.canonical(
                            ServiceRequestEnums.FaultCategory.class,
                            json.path("category").asText(null), "category");
                    String llmPriority = ServiceRequestEnums.canonical(
                            ServiceRequestEnums.Priority.class,
                            json.path("priority").asText(null), "priority");
                    if (llmCategory == null || llmPriority == null) {
                        status = "FALLBACK";
                        error = "AI 返回分类不完整，已回退规则建议";
                    } else {
                        category = llmCategory;
                        priority = llmPriority;
                        double llmConfidence = json.path("confidence").asDouble(confidence.doubleValue());
                        if (llmConfidence > 0 && llmConfidence <= 1) {
                            confidence = BigDecimal.valueOf(llmConfidence)
                                    .setScale(4, RoundingMode.HALF_UP);
                        }
                        String reason = json.path("reason").asText("");
                        explanation = rule.explanation()
                                + (reason.isBlank() ? "" : "；模型补充：" + truncate(reason, 300));
                        source = "LLM";
                        model = generated.model();
                    }
                } catch (RuntimeException | com.fasterxml.jackson.core.JsonProcessingException ex) {
                    log.warn("AI 受理返回解析失败，回退规则", ex);
                    status = "FALLBACK";
                    error = "AI 返回格式不合法，已回退规则建议";
                }
            }
        }
        List<AiDtos.KnowledgeRef> refs = knowledgeRefs(text);
        int latencyMs = elapsedMs(started);
        String analysisNo = numberGenerator.generate("AI", "AI_ANALYSIS");
        AiDtos.TriageResponse response = new AiDtos.TriageResponse(
                analysisNo, serviceRequestId, source, status, aiEnabled, category, priority,
                confidence, rule.missingFields(), rule.riskFlags(), refs, explanation,
                true, latencyMs, model);
        persist(analysisNo, "SERVICE_REQUEST_TRIAGE", serviceRequestId, null, text,
                source, status, model, confidence, null, category, priority,
                rule.missingFields(), rule.riskFlags(), refs, null, response, latencyMs, error);
        return response;
    }

    private void persist(String analysisNo, String type, Long serviceRequestId, Long workOrderId,
                         String input, String source, String status, String model,
                         BigDecimal confidence,
                         String summary, String suggestedCategory, String suggestedPriority,
                         List<String> missingFields, List<String> riskFlags,
                         List<AiDtos.KnowledgeRef> refs, String customerReply,
                         Object output, int latencyMs, String error) {
        try {
            AiAnalysisEntity entity = new AiAnalysisEntity();
            entity.setAnalysisNo(analysisNo);
            entity.setAnalysisType(type);
            entity.setServiceRequestId(serviceRequestId);
            entity.setWorkOrderId(workOrderId);
            entity.setInputHash(sha256(type + "|" + serviceRequestId + "|" + workOrderId + "|" + input));
            entity.setSource(source);
            entity.setStatus(status);
            entity.setModel(model);
            entity.setConfidence(confidence);
            entity.setSummary(truncate(summary, 4000));
            entity.setSuggestedFaultCategory(suggestedCategory);
            entity.setSuggestedPriority(suggestedPriority);
            entity.setMissingFieldsJson(toJson(missingFields));
            entity.setRiskFlagsJson(toJson(riskFlags));
            entity.setKnowledgeRefsJson(toJson(refs));
            entity.setCustomerReply(truncate(customerReply, 4000));
            entity.setOutputJson(toJson(output));
            entity.setLatencyMs(latencyMs);
            entity.setErrorMessage(truncate(error, 1000));
            AuthenticatedUser user = dataScope.current();
            entity.setCreatedBy(user.username());
            entity.setCreatedAt(now());
            analysisMapper.insert(entity);
        } catch (RuntimeException ex) {
            log.warn("AI 分析审计写入失败，type={}", type, ex);
        }
    }

    private List<AiDtos.KnowledgeRef> knowledgeRefs(String query) {
        if (!hasText(query)) {
            return List.of();
        }
        try {
            List<KnowledgeDtos.SearchHit> hits = knowledgeService.search(
                    new KnowledgeDtos.SearchRequest(truncate(query, MAX_TEXT), 3, null)).results();
            List<AiDtos.KnowledgeRef> refs = new ArrayList<>();
            for (KnowledgeDtos.SearchHit hit : hits) {
                refs.add(new AiDtos.KnowledgeRef(hit.citationId(), hit.docNo(), hit.title(),
                        hit.version(), hit.chunkNo(),
                        truncate(hit.content().replaceAll("\\s+", " "), 240), hit.score()));
            }
            return refs;
        } catch (RuntimeException ex) {
            log.warn("AI 辅助检索知识库失败，返回空引用", ex);
            return List.of();
        }
    }

    private LlmResult llm(String system, String user) {
        if (!aiProperties.isEnabled()) {
            return null;
        }
        ChatClient chatClient = chatClientProvider.getIfAvailable();
        if (chatClient == null) {
            log.warn("Spring AI ChatClient 未配置，回退规则");
            return null;
        }
        try {
            String content = chatClient.prompt()
                    .system(system)
                    .user(user)
                    .options(OpenAiChatOptions.builder()
                            .model(aiProperties.getChatModel())
                            .temperature(0.1)
                            .maxTokens(700)
                            .build())
                    .call()
                    .content();
            if (!hasText(content)) {
                log.warn("Spring AI 返回空内容，回退规则");
                return null;
            }
            return new LlmResult(content.trim(), "spring-ai:" + aiProperties.getChatModel());
        } catch (RuntimeException ex) {
            log.warn("Spring AI 调用失败，回退规则：{}", ex.getMessage());
            return null;
        }
    }

    private record LlmResult(String text, String model) {
    }

    private RepairRecordEntity latestRepairRecord(Long workOrderId) {
        return repairRecordMapper.selectOne(new LambdaQueryWrapper<RepairRecordEntity>()
                .eq(RepairRecordEntity::getWorkOrderId, workOrderId)
                .orderByDesc(RepairRecordEntity::getId)
                .last("LIMIT 1"));
    }

    private QuoteEntity latestQuote(Long workOrderId) {
        return quoteMapper.selectOne(new LambdaQueryWrapper<QuoteEntity>()
                .eq(QuoteEntity::getWorkOrderId, workOrderId)
                .orderByDesc(QuoteEntity::getVersion)
                .last("LIMIT 1"));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            return "[]";
        }
    }

    private static String stripCodeFence(String text) {
        String value = text == null ? "" : text.trim();
        if (value.startsWith("```")) {
            int start = value.indexOf('\n');
            int end = value.lastIndexOf("```");
            if (start >= 0 && end > start) {
                value = value.substring(start + 1, end).trim();
            }
        }
        return value;
    }

    private static int elapsedMs(long started) {
        return (int) Math.min(Integer.MAX_VALUE,
                (System.nanoTime() - started) / 1_000_000L);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(hash.length * 2);
            for (byte item : hash) {
                builder.append(String.format("%02x", item));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}