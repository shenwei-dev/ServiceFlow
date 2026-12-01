package com.serviceflow.exceptioncase;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.dispatch.DispatchDtos;
import com.serviceflow.dispatch.DispatchService;
import com.serviceflow.aiassist.AiDtos;
import com.serviceflow.exceptioncase.entity.ExceptionCaseEntity;
import com.serviceflow.knowledge.KnowledgeDtos;
import com.serviceflow.knowledge.KnowledgeService;
import com.serviceflow.masterdata.entity.InventoryEntity;
import com.serviceflow.masterdata.entity.PartCompatibilityEntity;
import com.serviceflow.masterdata.entity.SparePartEntity;
import com.serviceflow.masterdata.mapper.InventoryMapper;
import com.serviceflow.masterdata.mapper.PartCompatibilityMapper;
import com.serviceflow.masterdata.mapper.SparePartMapper;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.sla.SlaDtos;
import com.serviceflow.sla.SlaService;
import com.serviceflow.workorder.WorkOrderDtos;
import com.serviceflow.workorder.WorkOrderService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

@Component
public class DefaultAgentToolbox implements AgentToolbox {

    private final WorkOrderService workOrderService;
    private final SlaService slaService;
    private final DispatchService dispatchService;
    private final KnowledgeService knowledgeService;
    private final SparePartMapper sparePartMapper;
    private final InventoryMapper inventoryMapper;
    private final PartCompatibilityMapper compatibilityMapper;
    private final ObjectMapper objectMapper;

    public DefaultAgentToolbox(WorkOrderService workOrderService,
                               SlaService slaService,
                               DispatchService dispatchService,
                               KnowledgeService knowledgeService,
                               SparePartMapper sparePartMapper,
                               InventoryMapper inventoryMapper,
                               PartCompatibilityMapper compatibilityMapper,
                               ObjectMapper objectMapper) {
        this.workOrderService = workOrderService;
        this.slaService = slaService;
        this.dispatchService = dispatchService;
        this.knowledgeService = knowledgeService;
        this.sparePartMapper = sparePartMapper;
        this.inventoryMapper = inventoryMapper;
        this.compatibilityMapper = compatibilityMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    public ToolExecution execute(AgentEnums.ToolName tool, ExceptionCaseEntity exceptionCase) {
        long started = System.nanoTime();
        try {
            return switch (tool) {
                case WORK_ORDER -> workOrder(exceptionCase, started);
                case SLA -> sla(exceptionCase, started);
                case ENGINEER_CANDIDATES -> candidates(exceptionCase, started);
                case SPARE_INVENTORY -> inventory(exceptionCase, started);
                case KNOWLEDGE_SEARCH -> knowledge(exceptionCase, started);
            };
        } catch (RuntimeException ex) {
            return new ToolExecution(tool, AgentEnums.StepStatus.ERROR,
                    "工具执行失败：" + safeMessage(ex), input(exceptionCase), null, elapsed(started));
        }
    }

    private ToolExecution workOrder(ExceptionCaseEntity exceptionCase, long started) {
        WorkOrderDtos.Response workOrder = workOrderService.getResponse(exceptionCase.getWorkOrderId());
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("workOrderNo", workOrder.workOrderNo());
        output.put("status", workOrder.status());
        output.put("priority", workOrder.priority());
        output.put("faultCategory", workOrder.faultCategory());
        output.put("faultDescription", workOrder.faultDescription());
        output.put("warrantyStatus", workOrder.warrantyStatus());
        output.put("regionCode", workOrder.regionCode());
        output.put("currentEngineerId", workOrder.currentEngineerId());
        output.put("productModelId", productModelId(workOrder.productSnapshot()));
        output.put("exceptionFlags", workOrder.exceptionFlags());
        maybePut(output, "submittedAt", workOrder.submittedAt());
        return success(AgentEnums.ToolName.WORK_ORDER, "读取工单状态、故障与保修事实", started, output);
    }

    private ToolExecution sla(ExceptionCaseEntity exceptionCase, long started) {
        try {
            SlaDtos.SlaResponse sla = slaService.getResponse(exceptionCase.getWorkOrderId());
            Map<String, Object> output = new LinkedHashMap<>();
            output.put("available", true);
            output.put("priority", sla.priority());
            output.put("responseDueAt", sla.responseDueAt());
            output.put("resolutionDueAt", sla.resolutionDueAt());
            output.put("responseStatus", sla.responseStatus());
            output.put("resolutionStatus", sla.resolutionStatus());
            output.put("pausedDurationSeconds", sla.pausedDurationSeconds());
            output.put("lastEscalationLevel", sla.lastEscalationLevel());
            return success(AgentEnums.ToolName.SLA, "读取 SLA 响应/解决时限与暂停状态",
                    started, output);
        } catch (ServiceFlowException ex) {
            if (ex.errorCode() != ErrorCode.SLA_NOT_FOUND) {
                throw ex;
            }
            return success(AgentEnums.ToolName.SLA, "未找到 SLA 实例，按异常工单处理",
                    started, Map.of("available", false));
        }
    }

    private ToolExecution candidates(ExceptionCaseEntity exceptionCase, long started) {
        List<DispatchDtos.CandidateResponse> candidates = dispatchService.candidates(
                exceptionCase.getWorkOrderId());
        List<DispatchDtos.CandidateResponse> limited = candidates.stream()
                .limit(3)
                .toList();
        String summary = limited.isEmpty()
                ? "当前没有满足区域、技能与负载条件的候选工程师"
                : "读取到 " + limited.size() + " 名候选工程师";
        return success(AgentEnums.ToolName.ENGINEER_CANDIDATES, summary, started,
                Map.of("candidates", limited, "total", candidates.size()));
    }

    private ToolExecution inventory(ExceptionCaseEntity exceptionCase, long started) {
        JsonNode context = readContext(exceptionCase.getContextJson());
        Long partId = asLong(context, "sparePartId");
        String warehouse = asText(context, "warehouseCode");
        int requestedQuantity = Math.max(1, asInt(context, "quantity", 1));

        WorkOrderDtos.Response workOrder = workOrderService.getResponse(exceptionCase.getWorkOrderId());
        Long modelId = productModelId(workOrder.productSnapshot());
        if (partId == null && modelId == null) {
            Map<String, Object> output = new LinkedHashMap<>();
            output.put("missingContext", true);
            output.put("requestedQuantity", requestedQuantity);
            output.put("summary", "缺少备件申请上下文与产品型号，无法定位库存");
            return success(AgentEnums.ToolName.SPARE_INVENTORY,
                    "缺少备件申请上下文，建议人工核对缺货预占", started, output);
        }

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("requestedQuantity", requestedQuantity);
        output.put("warehouseCode", warehouse);
        output.put("productModelId", modelId);
        if (partId != null) {
            SparePartEntity part = sparePartMapper.selectById(partId);
            InventoryEntity current = findInventory(partId, warehouse);
            int available = available(current);
            output.put("requestedPartId", partId);
            output.put("requestedPartCode", part == null ? null : part.getPartCode());
            output.put("requestedPartName", part == null ? null : part.getPartName());
            output.put("requestedAvailable", available);
            output.put("requestedSufficient", available >= requestedQuantity);
            output.put("stockByWarehouse", stockByWarehouse(partId));
            if (modelId != null) {
                output.put("alternatives", compatibleAlternatives(modelId, partId, warehouse));
            }
        } else {
            output.put("inferredFromProduct", true);
            output.put("compatibleStock", compatibleAlternatives(modelId, null, warehouse));
        }
        String summary = "读取备件库存与兼容替代信息";
        return success(AgentEnums.ToolName.SPARE_INVENTORY, summary, started, output);
    }

    private ToolExecution knowledge(ExceptionCaseEntity exceptionCase, long started) {
        WorkOrderDtos.Response workOrder = workOrderService.getResponse(exceptionCase.getWorkOrderId());
        String query = (exceptionCase.getExceptionType() + " "
                + exceptionCase.getTriggerReason() + " "
                + (workOrder.faultDescription() == null ? "" : workOrder.faultDescription())).trim();
        KnowledgeDtos.SearchResponse search = knowledgeService.search(
                new KnowledgeDtos.SearchRequest(limit(query, 500), 3, null));
        List<AiDtos.KnowledgeRef> refs = search.results().stream()
                .map(hit -> new AiDtos.KnowledgeRef(hit.citationId(), hit.docNo(), hit.title(),
                        hit.version(), hit.chunkNo(), snippet(hit.content()), hit.score()))
                .toList();
        String summary = refs.isEmpty() ? "知识库未返回相关引用" : "检索到 " + refs.size() + " 条知识引用";
        return success(AgentEnums.ToolName.KNOWLEDGE_SEARCH, summary, started, Map.of("refs", refs));
    }

    private List<Map<String, Object>> stockByWarehouse(Long partId) {
        return inventoryMapper.selectList(new LambdaQueryWrapper<InventoryEntity>()
                        .eq(InventoryEntity::getSparePartId, partId))
                .stream()
                .map(inv -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("warehouseCode", inv.getWarehouseCode());
                    row.put("onHand", inv.getOnHandStock());
                    row.put("reserved", inv.getReservedStock());
                    row.put("available", available(inv));
                    return row;
                })
                .sorted(Comparator.comparing(row -> String.valueOf(row.get("warehouseCode"))))
                .toList();
    }

    private List<Map<String, Object>> compatibleAlternatives(Long modelId, Long excludePartId,
                                                             String preferredWarehouse) {
        List<PartCompatibilityEntity> compatibilities = compatibilityMapper.selectList(
                new LambdaQueryWrapper<PartCompatibilityEntity>()
                        .eq(PartCompatibilityEntity::getProductModelId, modelId)
                        .eq(PartCompatibilityEntity::getCompatible, true));
        List<Long> partIds = compatibilities.stream()
                .map(PartCompatibilityEntity::getSparePartId)
                .filter(id -> excludePartId == null || !excludePartId.equals(id))
                .distinct()
                .toList();
        if (partIds.isEmpty()) {
            return List.of();
        }
        Map<Long, SparePartEntity> parts = new LinkedHashMap<>();
        sparePartMapper.selectBatchIds(partIds).forEach(part -> parts.put(part.getId(), part));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (InventoryEntity inv : inventoryMapper.selectList(
                new LambdaQueryWrapper<InventoryEntity>().in(InventoryEntity::getSparePartId, partIds))) {
            int available = available(inv);
            if (available <= 0) {
                continue;
            }
            SparePartEntity part = parts.get(inv.getSparePartId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("partId", inv.getSparePartId());
            row.put("partCode", part == null ? null : part.getPartCode());
            row.put("partName", part == null ? null : part.getPartName());
            row.put("warehouseCode", inv.getWarehouseCode());
            row.put("available", available);
            row.put("preferredWarehouse", preferredWarehouse != null
                    && preferredWarehouse.equals(inv.getWarehouseCode()));
            rows.add(row);
        }
        rows.sort(Comparator
                .comparing((Map<String, Object> row) -> Boolean.TRUE.equals(row.get("preferredWarehouse")))
                .reversed()
                .thenComparing(row -> String.valueOf(row.get("partCode"))));
        return rows;
    }

    private InventoryEntity findInventory(Long partId, String warehouse) {
        LambdaQueryWrapper<InventoryEntity> wrapper = new LambdaQueryWrapper<InventoryEntity>()
                .eq(InventoryEntity::getSparePartId, partId);
        if (warehouse != null && !warehouse.isBlank()) {
            wrapper.eq(InventoryEntity::getWarehouseCode, warehouse);
        }
        return inventoryMapper.selectOne(wrapper.last("LIMIT 1"));
    }

    private int available(InventoryEntity inventory) {
        if (inventory == null) {
            return 0;
        }
        int onHand = inventory.getOnHandStock() == null ? 0 : inventory.getOnHandStock();
        int reserved = inventory.getReservedStock() == null ? 0 : inventory.getReservedStock();
        return Math.max(0, onHand - reserved);
    }

    private JsonNode readContext(String json) {
        if (json == null || json.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private Long asLong(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isNumber() || value.isTextual() ? value.asLong() : null;
    }

    private int asInt(JsonNode node, String field, int fallback) {
        JsonNode value = node.path(field);
        return value.isNumber() || value.isTextual() ? value.asInt() : fallback;
    }

    private String asText(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() && !value.asText().isBlank() ? value.asText() : null;
    }

    private Long productModelId(Map<String, Object> snapshot) {
        if (snapshot == null) {
            return null;
        }
        Object value = snapshot.get("productModelId");
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value != null) {
            try {
                return Long.parseLong(value.toString());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private ToolExecution success(AgentEnums.ToolName tool, String summary, long started, Object output) {
        return new ToolExecution(tool, AgentEnums.StepStatus.SUCCESS, summary,
                inputForTool(tool), output, elapsed(started));
    }

    private Map<String, Object> input(ExceptionCaseEntity exceptionCase) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("exceptionCaseId", exceptionCase.getId());
        input.put("workOrderId", exceptionCase.getWorkOrderId());
        return input;
    }

    private Map<String, Object> inputForTool(AgentEnums.ToolName tool) {
        return Map.of("tool", tool.name());
    }

    private long elapsed(long started) {
        return Math.max(0, (System.nanoTime() - started) / 1_000_000);
    }

    private String snippet(String content) {
        if (content == null) {
            return "";
        }
        return content.length() <= 240 ? content : content.substring(0, 240) + "…";
    }

    private String limit(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private void maybePut(Map<String, Object> map, String key, Object value) {
        if (value != null) {
            map.put(key, value);
        }
    }

    private String safeMessage(RuntimeException ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : limit(message, 300);
    }
}