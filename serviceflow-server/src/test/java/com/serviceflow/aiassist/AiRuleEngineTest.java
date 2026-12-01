package com.serviceflow.aiassist;

import com.serviceflow.quote.entity.QuoteEntity;
import com.serviceflow.workorder.WorkOrderStatus;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class AiRuleEngineTest {

    private final AiRuleEngine engine = new AiRuleEngine();

    @Test
    void safetySymptomsBecomeP1WithRiskAndMissingFields() {
        AiRuleEngine.TriageResult result = engine.triage(
                "打印机冒烟有焦味，无法开机，现场已断电", "无法开机", false, null);
        assertThat(result.faultCategory()).isEqualTo("POWER_FAILURE");
        assertThat(result.priority()).isEqualTo("P1");
        assertThat(result.riskFlags()).contains("SAFETY");
        assertThat(result.missingFields()).contains("errorCode", "productModel", "contactPhone");
        assertThat(result.confidence()).isGreaterThan(new BigDecimal("0.60"));
        assertThat(result.explanation()).contains("人工确认");
    }

    @Test
    void paperJamIsP2AndConsumableIsSeparated() {
        AiRuleEngine.TriageResult jam = engine.triage(
                "设备频繁卡纸，进纸时纸张停住", "卡纸", true, "13800000000");
        assertThat(jam.faultCategory()).isEqualTo("PAPER_JAM");
        assertThat(jam.priority()).isEqualTo("P2");

        AiRuleEngine.TriageResult toner = engine.triage(
                "提示缺粉，粉盒寿命到期", "缺粉", true, "13800000000");
        assertThat(toner.faultCategory()).isEqualTo("CONSUMABLE");
    }

    @Test
    void customerReplyIsAdvisoryAndDoesNotPromiseUnverifiedFacts() {
        WorkOrderEntity workOrder = new WorkOrderEntity();
        workOrder.setWorkOrderNo("WO20261130000001");
        workOrder.setStatus(WorkOrderStatus.PENDING_ASSIGNMENT.name());
        workOrder.setWarrantyStatus("IN_WARRANTY");
        QuoteEntity quote = new QuoteEntity();
        quote.setPayableAmount(new BigDecimal("0.00"));

        String reply = engine.customerReply(workOrder, quote);
        assertThat(reply).contains("WO20261130000001", "安排", "客服确认");
    }
}