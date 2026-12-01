package com.serviceflow.dispatch;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.masterdata.entity.EngineerEntity;
import com.serviceflow.masterdata.entity.EngineerSkillEntity;
import com.serviceflow.masterdata.mapper.EngineerMapper;
import com.serviceflow.masterdata.mapper.EngineerSkillMapper;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.workorder.entity.WorkOrderEntity;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;




@Service
public class EngineerCandidateService {

    private final EngineerMapper engineerMapper;
    private final EngineerSkillMapper engineerSkillMapper;
    private final ObjectMapper objectMapper;

    public EngineerCandidateService(EngineerMapper engineerMapper,
                                    EngineerSkillMapper engineerSkillMapper,
                                    ObjectMapper objectMapper) {
        this.engineerMapper = engineerMapper;
        this.engineerSkillMapper = engineerSkillMapper;
        this.objectMapper = objectMapper;
    }

    public List<DispatchDtos.CandidateResponse> candidates(WorkOrderEntity workOrder) {
        String productCategory = productCategory(workOrder);
        String faultCategory = workOrder.getFaultCategory();

        List<EngineerEntity> engineers = engineerMapper.selectList(
                new LambdaQueryWrapper<EngineerEntity>()
                        .eq(EngineerEntity::getRegionCode, workOrder.getRegionCode())
                        .eq(EngineerEntity::getEmploymentStatus, "ACTIVE")
                        .eq(EngineerEntity::getAcceptingOrders, true)
                        .orderByAsc(EngineerEntity::getId));

        List<DispatchDtos.CandidateResponse> result = new ArrayList<>();
        for (EngineerEntity engineer : engineers) {
            int active = value(engineer.getActiveOrderCount());
            int max = value(engineer.getMaxActiveOrders());
            if (max <= 0 || active >= max) {
                continue;
            }
            List<EngineerSkillEntity> skills = engineerSkillMapper.selectList(
                    new LambdaQueryWrapper<EngineerSkillEntity>()
                            .eq(EngineerSkillEntity::getEngineerId, engineer.getId()));
            List<EngineerSkillEntity> matched = skills.stream()
                    .filter(skill -> matches(skill, productCategory, faultCategory))
                    .toList();
            if (matched.isEmpty()) {
                continue;
            }
            String bestLevel = matched.stream()
                    .map(EngineerSkillEntity::getSkillLevel)
                    .max(Comparator.comparingInt(EngineerCandidateService::skillScore))
                    .orElse("JUNIOR");
            boolean certified = matched.stream()
                    .anyMatch(skill -> Boolean.TRUE.equals(skill.getCertified()));
            int score = skillScore(bestLevel) * 10 + (max - active) * 2 + (certified ? 5 : 0);

            List<String> reasons = new ArrayList<>();
            reasons.add("区域匹配 " + engineer.getRegionCode());
            reasons.add("技能 " + bestLevel + " 匹配 "
                    + (productCategory == null ? faultCategory : productCategory));
            reasons.add("当前负载 " + active + "/" + max);
            if (certified) {
                reasons.add("具备认证");
            }
            result.add(new DispatchDtos.CandidateResponse(
                    engineer.getId(), engineer.getEngineerNo(), engineer.getEngineerName(),
                    engineer.getRegionCode(), bestLevel, certified, active, max, score, reasons));
        }
        result.sort(Comparator.comparingInt(DispatchDtos.CandidateResponse::score).reversed()
                .thenComparing(DispatchDtos.CandidateResponse::engineerId));
        return result;
    }

    private String productCategory(WorkOrderEntity workOrder) {
        try {
            Map<String, Object> snapshot = objectMapper.readValue(
                    workOrder.getProductSnapshotJson(), new TypeReference<>() {
                    });
            Object category = snapshot.get("category");
            return category == null ? null : category.toString();
        } catch (JsonProcessingException ex) {
            throw new ServiceFlowException(ErrorCode.INTERNAL_ERROR, "产品快照不可解析");
        }
    }

    private static boolean matches(EngineerSkillEntity skill, String productCategory,
                                   String faultCategory) {
        String value = skill.getProductCategory();
        return (productCategory != null && productCategory.equals(value))
                || (faultCategory != null && faultCategory.equals(value));
    }

    private static int skillScore(String level) {
        if (level == null) {
            return 0;
        }
        return switch (level) {
            case "EXPERT" -> 4;
            case "SENIOR" -> 3;
            case "INTERMEDIATE" -> 2;
            case "JUNIOR" -> 1;
            default -> 0;
        };
    }

    private static int value(Integer number) {
        return number == null ? 0 : number;
    }
}
