package com.serviceflow.aiassist;

import com.serviceflow.parts.entity.PartReservationEntity;
import com.serviceflow.quote.entity.QuoteEntity;
import com.serviceflow.repair.entity.AcceptanceEntity;
import com.serviceflow.repair.entity.RepairRecordEntity;
import com.serviceflow.servicerequest.ServiceRequestEnums;
import com.serviceflow.workorder.WorkOrderStatus;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;


@Component
public class AiRuleEngine {

    private static final Pattern ERROR_CODE = Pattern.compile("(?i)\\bE\\d{3,}\\b|错误码\\s*[:：]?\\s*\\w+");
    private static final Map<String, List<String>> CATEGORY_KEYWORDS = new LinkedHashMap<>();
    private static final List<String> SAFETY_WORDS = List.of(
            "冒烟", "起火", "焦味", "漏电", "触电", "异味", "发热", "烧焦");
    private static final List<String> P1_WORDS = List.of(
            "无法开机", "全厂", "停产", "生产停机", "数据丢失", "大面积", "无法使用");
    private static final List<String> P2_WORDS = List.of(
            "卡纸", "黑带", "底灰", "漏粉", "偏色", "无法打印", "无法扫描", "离线", "故障");
    private static final List<String> P3_WORDS = List.of(
            "驱动", "设置", "速度慢", "咨询", "安装", "校准");

    static {
        CATEGORY_KEYWORDS.put("PRINT_QUALITY", List.of(
                "黑带", "底灰", "偏色", "漏粉", "打印空白", "条纹", "定影", "硒鼓", "墨粉", "碳粉", "颜色"));
        CATEGORY_KEYWORDS.put("PAPER_JAM", List.of(
                "卡纸", "进纸", "多页进纸", "出纸褶皱", "双面卡纸", "纸道"));
        CATEGORY_KEYWORDS.put("POWER_FAILURE", List.of(
                "无法开机", "不开机", "断电", "电源", "冒烟", "焦味", "漏电", "发热"));
        CATEGORY_KEYWORDS.put("SCAN_FAILURE", List.of(
                "扫描", "复印", "扫描模糊", "扫描卡纸", "扫描白条"));
        CATEGORY_KEYWORDS.put("NETWORK_FAILURE", List.of(
                "网络", "离线", "连接", "无线", "IP", "传真", "网卡"));
        CATEGORY_KEYWORDS.put("MECHANICAL_DAMAGE", List.of(
                "异响", "变形", "破损", "断裂", "机械", "卡扣", "外壳"));
        CATEGORY_KEYWORDS.put("CONSUMABLE", List.of(
                "缺粉", "耗材", "粉盒", "墨盒", "寿命", "加粉"));
    }

    public TriageResult triage(String rawDescription, String reportedFault,
                               boolean hasProduct, String contactPhone) {
        String text = normalize(rawDescription) + " " + normalize(reportedFault);
        String category = detectCategory(text);
        int matches = categoryMatches(text, category);
        List<String> riskFlags = riskFlags(text);
        String priority = detectPriority(text, riskFlags);
        List<String> missingFields = missingFields(rawDescription, reportedFault, category,
                hasProduct, contactPhone);
        BigDecimal confidence = confidence(category, matches, priority);
        String explanation = "规则命中故障类别 " + category + "，建议优先级 " + priority
                + "；该结果仅作受理建议，必须由客服人工确认。";
        return new TriageResult(category, priority, confidence, missingFields,
                riskFlags, explanation);
    }

    public SummaryResult summarize(WorkOrderEntity workOrder, RepairRecordEntity record,
                                   List<PartReservationEntity> parts,
                                   List<QuoteEntity> quotes,
                                   List<AcceptanceEntity> acceptances) {
        List<String> findings = new ArrayList<>();
        findings.add("工单 " + workOrder.getWorkOrderNo() + " 当前状态 " + workOrder.getStatus()
                + "，优先级 " + workOrder.getPriority());
        findings.add("故障分类 " + workOrder.getFaultCategory() + "，描述："
                + safe(workOrder.getFaultDescription()));
        findings.add("保修状态 " + workOrder.getWarrantyStatus()
                + (workOrder.getWarrantyBasis() == null ? "" : "（" + workOrder.getWarrantyBasis() + "）"));
        if (record != null) {
            if (hasText(record.getDiagnosisNote())) {
                findings.add("检查记录：" + record.getDiagnosisNote());
            }
            if (hasText(record.getCauseCategory()) || hasText(record.getCauseNote())) {
                findings.add("原因判断：" + nullToEmpty(record.getCauseCategory()) + " "
                        + nullToEmpty(record.getCauseNote()));
            }
            if (hasText(record.getRepairAction()) || hasText(record.getRepairResult())) {
                findings.add("维修动作：" + nullToEmpty(record.getRepairAction())
                        + "；结果：" + nullToEmpty(record.getRepairResult()));
            }
        }
        if (parts != null && !parts.isEmpty()) {
            findings.add("备件预占 " + parts.size() + " 条，状态："
                    + parts.stream().map(PartReservationEntity::getStatus).distinct().toList());
        }
        QuoteEntity latestQuote = latestQuote(quotes);
        if (latestQuote != null) {
            findings.add("最新报价 " + latestQuote.getQuoteNo() + "，状态 " + latestQuote.getStatus()
                    + "，应付 " + latestQuote.getPayableAmount() + " 元");
        }
        AcceptanceEntity latestAcceptance = latestAcceptance(acceptances);
        if (latestAcceptance != null) {
            findings.add("第 " + latestAcceptance.getAttemptNo() + " 次验收结果 "
                    + latestAcceptance.getResult()
                    + (hasText(latestAcceptance.getRejectReason())
                    ? "，驳回原因：" + latestAcceptance.getRejectReason() : ""));
        }
        List<String> pendingActions = pendingActions(workOrder, quotes);
        List<String> risks = summaryRisks(workOrder, record, latestQuote);
        String summary = truncate(String.join("；", findings), 4000);
        return new SummaryResult(summary, findings, pendingActions, risks);
    }

    public String customerReply(WorkOrderEntity workOrder, QuoteEntity latestQuote) {
        String reply = switch (WorkOrderStatus.valueOf(workOrder.getStatus())) {
            case PENDING_TRIAGE -> "您的报修已收到，客服正在确认故障信息。";
            case PENDING_ASSIGNMENT -> "您的报修已受理，正在安排合适的工程师。";
            case ASSIGNED -> "工程师已接单，将尽快与您联系确认上门时间。";
            case ACCEPTED -> "工程师已接单，正在准备上门检查。";
            case DIAGNOSING -> "工程师正在检查设备，完成后会向您说明处理方案。";
            case PENDING_PARTS -> "设备正在等待备件到货，我们会持续跟进。";
            case PENDING_QUOTE_APPROVAL -> "维修报价正在审批，审批通过后会继续处理。";
            case REPAIRING -> "设备维修正在进行，完成后会邀请您验收。";
            case PENDING_ACCEPTANCE -> "设备维修已完成，等待您验收确认。";
            case COMPLETED -> "设备维修已完成并通过验收。";
            case CLOSED -> "本次服务已完成并关闭，感谢您的配合。";
            case CANCELLED -> "本次服务已取消，如有疑问请联系客服。";
        };
        StringBuilder builder = new StringBuilder("您好，工单 ")
                .append(workOrder.getWorkOrderNo()).append("：").append(reply);
        if (latestQuote != null && latestQuote.getPayableAmount() != null) {
            if ("IN_WARRANTY".equals(workOrder.getWarrantyStatus())) {
                builder.append("本次维修在保修范围内，无需支付费用。");
            } else if (latestQuote.getPayableAmount().compareTo(BigDecimal.ZERO) > 0) {
                builder.append("当前应付金额为 ").append(latestQuote.getPayableAmount()).append(" 元。");
            }
        }
        builder.append("此草稿需客服确认后发送。");
        return truncate(builder.toString(), 4000);
    }

    private static String detectCategory(String text) {
        String best = "OTHER";
        int bestMatches = 0;
        for (Map.Entry<String, List<String>> entry : CATEGORY_KEYWORDS.entrySet()) {
            int matches = categoryMatches(text, entry.getKey());
            if (matches > bestMatches) {
                best = entry.getKey();
                bestMatches = matches;
            }
        }
        return best;
    }

    private static int categoryMatches(String text, String category) {
        List<String> keywords = CATEGORY_KEYWORDS.get(category);
        if (keywords == null) {
            return 0;
        }
        int matches = 0;
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                matches++;
            }
        }
        return matches;
    }

    private static String detectPriority(String text, List<String> riskFlags) {
        if (riskFlags.contains("SAFETY") || containsAny(text, SAFETY_WORDS)
                || containsAny(text, P1_WORDS)) {
            return ServiceRequestEnums.Priority.P1.name();
        }
        if (containsAny(text, P2_WORDS)) {
            return ServiceRequestEnums.Priority.P2.name();
        }
        if (containsAny(text, P3_WORDS)) {
            return ServiceRequestEnums.Priority.P3.name();
        }
        return ServiceRequestEnums.Priority.P3.name();
    }

    private static List<String> riskFlags(String text) {
        List<String> flags = new ArrayList<>();
        if (containsAny(text, SAFETY_WORDS)) {
            flags.add("SAFETY");
        }
        if (text.contains("数据丢失") || text.contains("文件丢失")) {
            flags.add("DATA_LOSS");
        }
        if (containsAny(text, List.of("停产", "全厂", "生产停机"))) {
            flags.add("BUSINESS_IMPACT");
        }
        return flags;
    }

    private static List<String> missingFields(String rawDescription, String reportedFault,
                                              String category, boolean hasProduct,
                                              String contactPhone) {
        List<String> missing = new ArrayList<>();
        if (!hasText(reportedFault)) {
            missing.add("reportedFault");
        }
        if (normalize(rawDescription).length() < 20) {
            missing.add("detailedSymptom");
        }
        if (!ERROR_CODE.matcher(normalize(rawDescription)).find()
                && List.of("POWER_FAILURE", "NETWORK_FAILURE", "PRINT_QUALITY").contains(category)) {
            missing.add("errorCode");
        }
        if (!hasProduct) {
            missing.add("productModel");
        }
        if (!hasText(contactPhone)) {
            missing.add("contactPhone");
        }
        return missing;
    }

    private static BigDecimal confidence(String category, int matches, String priority) {
        if ("OTHER".equals(category)) {
            return BigDecimal.valueOf(0.35).setScale(4, RoundingMode.HALF_UP);
        }
        double value = 0.55 + Math.min(0.2, matches * 0.06);
        if ("P1".equals(priority)) {
            value += 0.1;
        }
        return BigDecimal.valueOf(Math.min(0.95, value)).setScale(4, RoundingMode.HALF_UP);
    }

    private static List<String> pendingActions(WorkOrderEntity workOrder, List<QuoteEntity> quotes) {
        List<String> actions = new ArrayList<>();
        WorkOrderStatus status = WorkOrderStatus.valueOf(workOrder.getStatus());
        switch (status) {
            case PENDING_TRIAGE -> actions.add("完成受理确认并转工单");
            case PENDING_ASSIGNMENT -> actions.add("安排工程师派单");
            case ASSIGNED -> actions.add("跟进工程师接单");
            case ACCEPTED -> actions.add("等待工程师开始检查");
            case DIAGNOSING -> actions.add("补全检查记录、备件与报价");
            case PENDING_PARTS -> actions.add("跟进备件到货与领用");
            case PENDING_QUOTE_APPROVAL -> actions.add("等待报价审批");
            case REPAIRING -> actions.add("完成维修并提交验收");
            case PENDING_ACCEPTANCE -> actions.add("等待客户验收");
            case COMPLETED -> actions.add("完成结算并关闭工单");
            case CLOSED, CANCELLED -> {
            }
        }
        if (quotes == null || quotes.stream().noneMatch(q -> "APPROVED".equals(q.getStatus()))) {
            if (List.of(WorkOrderStatus.DIAGNOSING, WorkOrderStatus.REPAIRING,
                    WorkOrderStatus.PENDING_ACCEPTANCE).contains(status)
                    && !"IN_WARRANTY".equals(workOrder.getWarrantyStatus())
                    && !actions.contains("创建报价并提交审批")) {
                actions.add("创建报价并提交审批");
            }
        }
        return actions;
    }

    private static List<String> summaryRisks(WorkOrderEntity workOrder, RepairRecordEntity record,
                                             QuoteEntity latestQuote) {
        List<String> risks = new ArrayList<>();
        String text = nullToEmpty(workOrder.getFaultDescription()) + " "
                + (record == null ? "" : nullToEmpty(record.getDiagnosisNote()));
        if (containsAny(text, SAFETY_WORDS)) {
            risks.add("SAFETY");
        }
        if (workOrder.getReworkCount() != null && workOrder.getReworkCount() > 0) {
            risks.add("REWORK");
        }
        if (hasText(workOrder.getExceptionFlags())) {
            risks.add("EXCEPTION_FLAG");
        }
        if (latestQuote != null && "REJECTED".equals(latestQuote.getStatus())) {
            risks.add("QUOTE_REJECTED");
        }
        return risks;
    }

    private static QuoteEntity latestQuote(List<QuoteEntity> quotes) {
        if (quotes == null || quotes.isEmpty()) {
            return null;
        }
        return quotes.stream().max((left, right) ->
                Integer.compare(left.getVersion(), right.getVersion())).orElse(null);
    }

    private static AcceptanceEntity latestAcceptance(List<AcceptanceEntity> acceptances) {
        if (acceptances == null || acceptances.isEmpty()) {
            return null;
        }
        return acceptances.stream().max((left, right) ->
                Integer.compare(left.getAttemptNo(), right.getAttemptNo())).orElse(null);
    }

    private static boolean containsAny(String text, List<String> words) {
        for (String word : words) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    public record TriageResult(
            String faultCategory,
            String priority,
            BigDecimal confidence,
            List<String> missingFields,
            List<String> riskFlags,
            String explanation) {
    }

    public record SummaryResult(
            String summary,
            List<String> keyFindings,
            List<String> pendingActions,
            List<String> riskFlags) {
    }
}