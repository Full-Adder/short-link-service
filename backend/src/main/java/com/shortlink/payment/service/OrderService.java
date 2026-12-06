package com.shortlink.payment.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.shortlink.common.api.PageResponse;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.payment.dto.CreateOrderResponse;
import com.shortlink.payment.dto.OrderVO;
import com.shortlink.payment.entity.Order;
import com.shortlink.payment.gateway.PaymentChannelUnavailableException;
import com.shortlink.payment.gateway.PaymentGateway;
import com.shortlink.payment.gateway.PaymentGatewayRegistry;
import com.shortlink.payment.mapper.OrderMapper;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 订单（API #19–#22 / M06）：下单幂等、30 分钟超时（惰性 + 定时）、查询。
 */
@Service
@RequiredArgsConstructor
public class OrderService {

    private static final Set<String> STATUSES = Set.of("PENDING", "PAID", "TIMEOUT", "CLOSED");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final OrderMapper orderMapper;
    private final PlanService planService;
    private final PaymentGatewayRegistry gatewayRegistry;
    private final Clock clock;

    @Transactional(noRollbackFor = BizException.class)
    public CreateOrderOutcome create(long userId, String planCode, String rawProvider) {
        PlanService.Plan plan = planService.require(planCode);
        String provider = rawProvider == null ? "" : rawProvider.trim().toUpperCase(Locale.ROOT);
        PaymentGateway gateway = gatewayRegistry.get(provider);
        if (gateway == null || !gateway.enabled()) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "参数校验失败",
                    Map.of("errors", List.of(Map.of("field", "provider", "message", "渠道未启用"))));
        }
        LocalDateTime now = LocalDateTime.now(clock);
        Order pending = orderMapper.selectOne(new QueryWrapper<Order>()
                .eq("user_id", userId).eq("plan_code", plan.code()).eq("provider", provider)
                .eq("status", "PENDING").gt("pay_expire_at", now)
                .orderByDesc("created_at").last("LIMIT 1"));
        if (pending != null) {
            return new CreateOrderOutcome(pending, gateway.createPayParams(pending), true);
        }
        Order order = new Order();
        order.setOrderNo(newOrderNo(now));
        order.setUserId(userId);
        order.setPlanCode(plan.code());
        order.setPlanName(plan.name());
        order.setAmount(plan.price());
        order.setCurrency("CNY");
        order.setProvider(provider);
        order.setStatus("PENDING");
        order.setPayExpireAt(now.plusMinutes(30));
        insertWithRetry(order);
        try {
            return new CreateOrderOutcome(order, gateway.createPayParams(order), false);
        } catch (PaymentChannelUnavailableException ex) {
            // C-M2：渠道不可用时把订单置 CLOSED，否则之后的下单会被幂等逻辑命中、反复失败（用户 30 分钟无法下单）
            orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                    .eq(Order::getId, order.getId())
                    .eq(Order::getStatus, "PENDING")
                    .set(Order::getStatus, "CLOSED")
                    .set(Order::getClosedAt, now));
            throw new BizException(ErrorCode.PAYMENT_CHANNEL_UNAVAILABLE);
        }
    }

    public PageResponse<OrderVO> list(long userId, String status, int page, int size) {
        validatePage(page, size);
        String filter = status == null || status.isBlank() ? null : status.trim().toUpperCase(Locale.ROOT);
        if (filter != null && !STATUSES.contains(filter)) {
            throw new BizException(ErrorCode.VALIDATION_FAILED);
        }
        closeExpired(userId);
        QueryWrapper<Order> wrapper = new QueryWrapper<Order>().eq("user_id", userId);
        if (filter != null) {
            wrapper.eq("status", filter);
        }
        wrapper.orderByDesc("created_at");
        Page<Order> result = orderMapper.selectPage(new Page<>(page, size), wrapper);
        List<OrderVO> list = result.getRecords().stream().map(OrderVO::from).toList();
        return PageResponse.of(result.getCurrent(), result.getSize(), result.getTotal(), list);
    }

    public OrderVO detail(long userId, String orderNo) {
        closeExpired(userId);
        Order order = orderMapper.selectOne(new QueryWrapper<Order>()
                .eq("order_no", orderNo).eq("user_id", userId));
        if (order == null) {
            throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        }
        return OrderVO.from(order);
    }

    /** 定时任务：把所有超时未支付订单置 TIMEOUT（Q-10 A：惰性 + 低频补偿）。 */
    @Transactional
    public int closeAllExpired() {
        LocalDateTime now = LocalDateTime.now(clock);
        return orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getStatus, "PENDING")
                .lt(Order::getPayExpireAt, now)
                .set(Order::getStatus, "TIMEOUT")
                .set(Order::getClosedAt, now));
    }

    private void closeExpired(long userId) {
        LocalDateTime now = LocalDateTime.now(clock);
        orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getUserId, userId)
                .eq(Order::getStatus, "PENDING")
                .lt(Order::getPayExpireAt, now)
                .set(Order::getStatus, "TIMEOUT")
                .set(Order::getClosedAt, now));
    }

    private void insertWithRetry(Order order) {
        for (int attempt = 1; attempt <= 5; attempt++) {
            try {
                orderMapper.insert(order);
                return;
            } catch (DuplicateKeyException ex) {
                order.setOrderNo(newOrderNo(LocalDateTime.now(clock)));
            }
        }
        throw new BizException(ErrorCode.SYSTEM_ERROR);
    }

    private static String newOrderNo(LocalDateTime now) {
        return "SL" + DAY.format(now) + String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    private static void validatePage(int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new BizException(ErrorCode.VALIDATION_FAILED);
        }
    }

    public record CreateOrderOutcome(Order order, Map<String, Object> payParams, boolean existing) {
        public CreateOrderResponse toResponse() {
            return CreateOrderResponse.from(order, payParams);
        }
    }
}
