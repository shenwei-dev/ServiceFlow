package com.serviceflow.exceptioncase;

import com.serviceflow.aiassist.AiDtos;
import com.serviceflow.dispatch.DispatchDtos;
import com.serviceflow.exceptioncase.entity.ExceptionCaseEntity;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;





@Component
public class AgentOrchestrator {

    private static final String MODEL = "rule-agent-v1";

    private final AgentToolbox toolbox;
    private final AgentProperties properties;

    public AgentOrchestrator(AgentToolbox toolbox, AgentProperties properties) {
        this.toolbox = toolbox;
        this.properties = properties;
    }

    public AgentOutcome execute(ExceptionCaseEntity exceptionCase) {
        long started = System.currentTimeMillis();
        int maxSteps = Math.max(1, properties.getMaxSteps());
        long deadline = started + Math.max(1, properties.getTimeoutSeconds()) * 1000L;
        List<AgentEnums.ToolName> plan = plan(exceptionCase.getExceptionType());
        List<AgentToolbox.ToolExecution> steps = new ArrayList<>();
        boolean timeout = false;
        boolean truncated = false;

        for (AgentEnums.ToolName tool : plan) {
            if (steps.size() >= maxSteps) {
                truncated = true;
                break;
            }
            if (System.currentTimeMillis() >= deadline) {
                timeout = true;
                break;
            }
            AgentToolbox.ToolExecution execution;
            try {
                execution = toolbox.execute(tool, exceptionCase);
            } catch (RuntimeException ex) {
                execution = new AgentToolbox.ToolExecution(tool, AgentEnums.StepStatus.ERROR,
                        "工具异常：" + safeMessage(ex), Map.of("tool", tool.name()), null, 0);
            }
            steps.add(execution);
            if (System.currentTimeMillis() >= deadline && steps.size() < plan.size()) {
                timeout = true;
                break;
            }
        }

        if (System.currentTimeMillis() >= deadline) {
            timeout = true;
        }
        if (steps.isEmpty()) {
            return failed(exceptionCase, started);
        }
        boolean anyError = steps.stream().anyMatch(step -> step.status() == AgentEnums.StepStatus.ERROR);
        AgentEnums.RunStatus status;
        if (timeout) {
            status = AgentEnums.RunStatus.TIMEOUT;
        } else if (anyError || truncated) {
            status = AgentEnums.RunStatus.DEGRADED;
        } else {
            status = AgentEnums.RunStatus.COMPLETED;
        }

        Analysis analysis = analyze(exceptionCase, steps, status);
        return new AgentOutcome(status, steps, analysis.conclusion(), analysis.recommendation(),
                analysis.recommendedActions(), analysis.missingInformation(), analysis.knowledgeRefs(),
                analysis.confidence(), analysis.riskLevel(), MODEL,
                errorMessage(steps), System.currentTimeMillis() - started);
    }

    private AgentOutcome failed(ExceptionCaseEntity exceptionCase, long started) {
        return new AgentOutcome(AgentEnums.RunStatus.FAILED, List.of(),
                "异常调查未能取得任何事实。",
                "建议人工核查工单、SLA、库存与派单记录，并在确认后手工处置。",
                List.of("人工核查工单事实", "人工核对候选工程师与库存", "记录人工处置结论"),
                List.of("未取得工单事实"), List.of(), BigDecimal.valueOf(0.2),
                "HIGH", MODEL, "未执行任何工具", System.currentTimeMillis() - started);
    }

    private List<AgentEnums.ToolName> plan(String exceptionType) {
        List<AgentEnums.ToolName> plan = new ArrayList<>();
        plan.add(AgentEnums.ToolName.WORK_ORDER);
        plan.add(AgentEnums.ToolName.SLA);
        if ("NO_AVAILABLE_ENGINEER".equalsIgnoreCase(exceptionType)) {
            plan.add(AgentEnums.ToolName.ENGINEER_CANDIDATES);
        } else if ("PART_SHORTAGE".equalsIgnoreCase(exceptionType)) {
            plan.add(AgentEnums.ToolName.SPARE_INVENTORY);
        }
        plan.add(AgentEnums.ToolName.KNOWLEDGE_SEARCH);
        return plan;
    }

    @SuppressWarnings("unchecked")
    private Analysis analyze(ExceptionCaseEntity exceptionCase, List<AgentToolbox.ToolExecution> steps,
                             AgentEnums.RunStatus status) {
        Map<String, Object> workOrder = outputMap(steps, AgentEnums.ToolName.WORK_ORDER);
        Map<String, Object> sla = outputMap(steps, AgentEnums.ToolName.SLA);
        Map<String, Object> inventory = outputMap(steps, AgentEnums.ToolName.SPARE_INVENTORY);
        List<DispatchDtos.CandidateResponse> candidates = List.of();
        for (AgentToolbox.ToolExecution step : steps) {
            if (step.tool() == AgentEnums.ToolName.ENGINEER_CANDIDATES && step.output() instanceof Map<?, ?> map) {
                Object value = map.get("candidates");
                if (value instanceof List<?> list) {
                    candidates = (List<DispatchDtos.CandidateResponse>) list;
                }
            }
        }
        List<AiDtos.KnowledgeRef> refs = List.of();
        for (AgentToolbox.ToolExecution step : steps) {
            if (step.tool() == AgentEnums.ToolName.KNOWLEDGE_SEARCH && step.output() instanceof Map<?, ?> map) {
                Object value = map.get("refs");
                if (value instanceof List<?> list) {
                    refs = (List<AiDtos.KnowledgeRef>) list;
                }
            }
        }

        String priority = string(workOrder.get("priority"));
        boolean breached = "BREACHED".equalsIgnoreCase(string(sla.get("responseStatus")))
                || "BREACHED".equalsIgnoreCase(string(sla.get("resolutionStatus")));
        boolean highRisk = "P1".equalsIgnoreCase(priority) || breached;
        String risk = highRisk ? "HIGH" : ("P2".equalsIgnoreCase(priority) ? "MEDIUM" : "LOW");

        List<String> actions = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        String conclusion;
        String recommendation;
        String type = exceptionCase.getExceptionType() == null ? "" : exceptionCase.getExceptionType();

        if ("NO_AVAILABLE_ENGINEER".equalsIgnoreCase(type)) {
            if (candidates.isEmpty()) {
                conclusion = "当前仍没有满足区域、技能与负载条件的候选工程师。";
                recommendation = "建议扩大服务区域、调整技能匹配或与客户改约上门时间，并由服务主管确认。";
                actions.add("重新尝试候选匹配");
                actions.add("联系客户改约或调整服务区域");
                actions.add("升级服务主管确认");
            } else {
                DispatchDtos.CandidateResponse top = candidates.get(0);
                conclusion = "重新查询到 " + candidates.size() + " 名候选工程师，最高评分 "
                        + top.score() + "。";
                recommendation = "建议人工确认后派单给 " + top.engineerName()
                        + "（" + top.regionCode() + "，评分 " + top.score() + "）。";
                actions.add("人工确认候选工程师技能与负载");
                actions.add("重新发起派单");
                if (candidates.size() > 1) {
                    actions.add("保留备选工程师");
                }
            }
            if (!workOrder.containsKey("currentEngineerId")
                    && !workOrder.containsKey("status")) {
                missing.add("工单事实");
            }
        } else if ("PART_SHORTAGE".equalsIgnoreCase(type)) {
            if (Boolean.TRUE.equals(inventory.get("missingContext"))) {
                conclusion = "缺少备件申请上下文，无法定位具体缺货备件与仓库。";
                recommendation = "建议人工核对缺货预占记录、备件主数据和工单产品型号。";
                actions.add("核对缺货预占记录");
                actions.add("核对备件主数据与兼容关系");
                actions.add("必要时跨仓调拨或联系供应商");
                missing.add("备件申请上下文");
            } else {
                String partCode = string(inventory.get("requestedPartCode"));
                Object available = inventory.get("requestedAvailable");
                Object requested = inventory.get("requestedQuantity");
                boolean sufficient = Boolean.TRUE.equals(inventory.get("requestedSufficient"));
                if (partCode != null) {
                    conclusion = "备件 " + partCode + " 当前可用量 " + available
                            + "，申请数量 " + requested + "。";
                } else {
                    conclusion = "已读取产品型号的兼容备件库存。";
                }
                List<Map<String, Object>> alternatives = mapList(inventory.get("alternatives"));
                if (!alternatives.isEmpty()) {
                    Map<String, Object> alternative = alternatives.get(0);
                    recommendation = "建议优先调拨/替换为兼容备件 " + string(alternative.get("partCode"))
                            + "（仓库 " + string(alternative.get("warehouseCode"))
                            + "，可用 " + alternative.get("available") + "）后重新预占。";
                    actions.add("确认兼容备件与客户设备匹配");
                    actions.add("跨仓调拨或替换预占");
                    actions.add("更新客户交付时间");
                } else if (sufficient) {
                    recommendation = "当前库存已可满足申请数量，建议重新执行备件预占。";
                    actions.add("重新执行备件预占");
                } else {
                    recommendation = "当前仓库与兼容备件均无法满足，建议联系供应商、跨仓调拨或与客户改约。";
                    actions.add("联系供应商或跨仓调拨");
                    actions.add("与客户改约并记录原因");
                    actions.add("升级服务主管确认");
                    missing.add("可用备件或替代件");
                }
            }
        } else {
            conclusion = "异常类型 " + type + " 暂无专用处置策略。";
            recommendation = "建议人工核查工单、SLA、库存与派单条件后处置。";
            actions.add("人工核查工单事实");
            actions.add("人工核对 SLA 与资源");
        }

        if (!Boolean.TRUE.equals(sla.get("available"))) {
            missing.add("SLA 实例");
        }
        if (refs.isEmpty()) {
            missing.add("知识引用");
        }
        double confidence = 0.55;
        if (!workOrder.isEmpty()) {
            confidence += 0.10;
        }
        if (Boolean.TRUE.equals(sla.get("available"))) {
            confidence += 0.05;
        }
        if ("NO_AVAILABLE_ENGINEER".equalsIgnoreCase(type) && !candidates.isEmpty()) {
            confidence += 0.15;
        }
        if ("PART_SHORTAGE".equalsIgnoreCase(type) && !inventory.isEmpty()) {
            confidence += 0.15;
        }
        if (!refs.isEmpty()) {
            confidence += 0.05;
        }
        if (highRisk) {
            confidence -= 0.05;
        }
        if (status == AgentEnums.RunStatus.DEGRADED) {
            confidence -= 0.10;
        }
        if (status == AgentEnums.RunStatus.TIMEOUT) {
            confidence -= 0.20;
        }
        confidence = Math.max(0.20, Math.min(0.95, confidence));
        return new Analysis(conclusion, recommendation, List.copyOf(actions), List.copyOf(missing),
                List.copyOf(refs), BigDecimal.valueOf(confidence).setScale(4, RoundingMode.HALF_UP), risk);
    }

    private Map<String, Object> outputMap(List<AgentToolbox.ToolExecution> steps, AgentEnums.ToolName tool) {
        for (AgentToolbox.ToolExecution step : steps) {
            if (step.tool() == tool && step.output() instanceof Map<?, ?> map) {
                Map<String, Object> output = new LinkedHashMap<>();
                map.forEach((key, value) -> output.put(String.valueOf(key), value));
                return output;
            }
        }
        return Map.of();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> mapList(Object value) {
        if (value instanceof List<?> list) {
            return (List<Map<String, Object>>) list;
        }
        return List.of();
    }

    private String string(Object value) {
        return value == null ? null : value.toString();
    }

    private String errorMessage(List<AgentToolbox.ToolExecution> steps) {
        List<String> errors = steps.stream()
                .filter(step -> step.status() == AgentEnums.StepStatus.ERROR)
                .map(step -> step.tool().name() + ": " + step.summary())
                .toList();
        return errors.isEmpty() ? null : String.join("; ", errors);
    }

    private String safeMessage(RuntimeException ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }

    public record AgentOutcome(
            AgentEnums.RunStatus status,
            List<AgentToolbox.ToolExecution> steps,
            String conclusion,
            String recommendation,
            List<String> recommendedActions,
            List<String> missingInformation,
            List<AiDtos.KnowledgeRef> knowledgeRefs,
            BigDecimal confidence,
            String riskLevel,
            String model,
            String errorMessage,
            long elapsedMs) {
    }

    private record Analysis(
            String conclusion,
            String recommendation,
            List<String> recommendedActions,
            List<String> missingInformation,
            List<AiDtos.KnowledgeRef> knowledgeRefs,
            BigDecimal confidence,
            String riskLevel) {
    }
}