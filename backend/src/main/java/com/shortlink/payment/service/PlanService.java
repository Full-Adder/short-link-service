package com.shortlink.payment.service;

import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.payment.dto.PlanVO;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 套餐常量（VIP-01 / BR-39）：月付 19.9 / 年付 199，年付仅折扣，不额外附加权益。
 */
@Service
public class PlanService {

    public record Plan(String code, String name, BigDecimal price, int durationDays) {
    }

    private static final List<Plan> PLANS = List.of(
            new Plan("VIP_MONTHLY", "VIP 月付", new BigDecimal("19.90"), 30),
            new Plan("VIP_YEARLY", "VIP 年付", new BigDecimal("199.00"), 365));
    private static final Map<String, Plan> BY_CODE = PLANS.stream()
            .collect(java.util.stream.Collectors.toUnmodifiableMap(Plan::code, plan -> plan));

    public List<PlanVO> list() {
        return PLANS.stream()
                .map(plan -> new PlanVO(plan.code(), plan.name(), plan.price(), "CNY", plan.durationDays()))
                .toList();
    }

    public Plan require(String code) {
        Plan plan = BY_CODE.get(code);
        if (plan == null) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "参数校验失败");
        }
        return plan;
    }
}
