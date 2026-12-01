package com.serviceflow.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.aiassist.AiDtos;
import com.serviceflow.exceptioncase.AgentEnums;
import com.serviceflow.exceptioncase.AgentToolbox;
import com.serviceflow.exceptioncase.entity.ExceptionCaseEntity;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;




public class FixtureAgentToolbox implements AgentToolbox {

    private final ObjectMapper objectMapper;

    public FixtureAgentToolbox(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public ToolExecution execute(AgentEnums.ToolName tool, ExceptionCaseEntity exceptionCase) {
        JsonNode context = context(exceptionCase);
        Map<String, Object> output = switch (tool) {
            case WORK_ORDER -> workOrder(context);
            case SLA -> sla(context);
            case ENGINEER_CANDIDATES -> Map.of("candidates", List.of());
            case SPARE_INVENTORY -> inventory(context);
            case KNOWLEDGE_SEARCH -> knowledge();
        };
        return new ToolExecution(tool, AgentEnums.StepStatus.SUCCESS,
                "评测夹具返回固定只读事实", Map.of("scenario", "EVALUATION"),
                output, 1);
    }

    private Map<String, Object> workOrder(JsonNode context) {
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("workOrderNo", "EVAL-WO-" + text(context, "exceptionType", "UNKNOWN"));
        output.put("status", "DIAGNOSING");
        output.put("priority", text(context, "priority", "P3"));
        output.put("currentEngineerId", 5003L);
        output.put("warrantyStatus", "IN_WARRANTY");
        output.put("regionCode", "CN-EAST");
        output.put("faultCategory", text(context, "exceptionType", "OTHER"));
        return output;
    }

    private Map<String, Object> sla(JsonNode context) {
        Map<String, Object> output = new LinkedHashMap<>();
        String status = text(context, "slaStatus", "AT_RISK");
        output.put("available", true);
        output.put("responseStatus", status);
        output.put("resolutionStatus", status);
        return output;
    }

    private Map<String, Object> inventory(JsonNode context) {
        Map<String, Object> output = new LinkedHashMap<>();
        if (context.path("missingContext").asBoolean(false)) {
            output.put("missingContext", true);
            return output;
        }
        output.put("missingContext", false);
        output.put("requestedPartCode", text(context, "requestedPartCode", "UNKNOWN"));
        output.put("requestedAvailable", context.path("requestedAvailable").asInt(0));
        output.put("requestedQuantity", context.path("requestedQuantity").asInt(0));
        output.put("requestedSufficient", context.path("requestedSufficient").asBoolean(false));
        List<Map<String, Object>> alternatives = new ArrayList<>();
        for (JsonNode item : context.path("alternatives")) {
            Map<String, Object> alternative = new LinkedHashMap<>();
            alternative.put("partCode", text(item, "partCode", "UNKNOWN"));
            alternative.put("warehouseCode", text(item, "warehouseCode", "UNKNOWN"));
            alternative.put("available", item.path("available").asInt(0));
            alternatives.add(alternative);
        }
        output.put("alternatives", alternatives);
        return output;
    }

    private Map<String, Object> knowledge() {
        AiDtos.KnowledgeRef ref = new AiDtos.KnowledgeRef(
                "EVAL-CITATION-1", "KD-MANUAL-001", "定影组件更换手册",
                1, 1, "评测夹具引用：按手册核对兼容备件与处置步骤。",
                BigDecimal.valueOf(0.90));
        return Map.of("refs", List.of(ref));
    }

    private JsonNode context(ExceptionCaseEntity exceptionCase) {
        String json = exceptionCase.getContextJson();
        if (json == null || json.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private String text(JsonNode node, String field, String fallback) {
        String value = node.path(field).asText(null);
        return value == null || value.isBlank() ? fallback : value;
    }
}