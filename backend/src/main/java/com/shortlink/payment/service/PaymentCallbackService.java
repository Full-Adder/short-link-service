package com.shortlink.payment.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.membership.service.MembershipService;
import com.shortlink.payment.entity.Order;
import com.shortlink.payment.entity.PaymentCallback;
import com.shortlink.payment.gateway.CallbackPayload;
import com.shortlink.payment.gateway.PaymentGateway;
import com.shortlink.payment.gateway.PaymentGatewayRegistry;
import com.shortlink.payment.mapper.OrderMapper;
import com.shortlink.payment.mapper.PaymentCallbackMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 支付回调（API #23 / BR-44～46）：验签 → 金额 → 通知去重 → 订单 CAS → 会员叠加 → 回调落库。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentCallbackService {

    private final PaymentGatewayRegistry gatewayRegistry;
    private final OrderMapper orderMapper;
    private final PaymentCallbackMapper paymentCallbackMapper;
    private final PlanService planService;
    private final MembershipService membershipService;
    private final Clock clock;

    @Transactional(noRollbackFor = BizException.class)
    public void handle(String rawProvider, String rawBody) {
        String provider = rawProvider == null ? "" : rawProvider.trim().toUpperCase();
        PaymentGateway gateway = gatewayRegistry.get(provider);
        if (gateway == null || !gateway.enabled()) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        CallbackPayload payload = gateway.parseCallback(rawBody);
        String externalId = payload.notificationId() == null
                ? "unknown-" + (clock.millis() / 60_000) : payload.notificationId();
        if (!payload.signatureValid()) {
            record(payload.orderNo(), provider, externalId, false, payload.amount(), "REJECTED", "验签失败", rawBody);
            throw new BizException(ErrorCode.CALLBACK_SIGNATURE_INVALID);
        }
        if (payload.orderNo() == null) {
            record(null, provider, externalId, true, payload.amount(), "REJECTED", "订单号缺失", rawBody);
            throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        }
        Order order = orderMapper.selectOne(new QueryWrapper<Order>().eq("order_no", payload.orderNo()));
        if (order == null) {
            record(payload.orderNo(), provider, externalId, true, payload.amount(), "REJECTED", "订单不存在", rawBody);
            throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        }
        if (!provider.equals(order.getProvider())) {
            record(order.getOrderNo(), provider, externalId, true, payload.amount(), "REJECTED", "渠道不一致", rawBody);
            throw new BizException(ErrorCode.CALLBACK_SIGNATURE_INVALID);
        }
        // C-H2：金额是 BR-44 的强制校验项，缺失视为不一致，所有渠道一视同仁（Q-11 定 B）
        if (payload.amount() == null || payload.amount().compareTo(order.getAmount()) != 0) {
            record(order.getOrderNo(), provider, externalId, true, payload.amount(), "REJECTED",
                    payload.amount() == null ? "金额缺失" : "金额不一致", rawBody);
            throw new BizException(ErrorCode.PAYMENT_AMOUNT_MISMATCH);
        }
        if (!payload.success()) {
            record(order.getOrderNo(), provider, externalId, true, payload.amount(), "REJECTED", "支付失败", rawBody);
            return;
        }
        if (paymentCallbackMapper.selectCount(new QueryWrapper<PaymentCallback>()
                .eq("provider", provider).eq("external_id", externalId)) > 0) {
            // 同一通知重投：唯一键拦截，不新增记录、不重复发放
            return;
        }
        if ("PAID".equals(order.getStatus())) {
            record(order.getOrderNo(), provider, externalId, true, payload.amount(), "DUPLICATE", "订单已支付", rawBody);
            return;
        }
        if ("TIMEOUT".equals(order.getStatus()) || "CLOSED".equals(order.getStatus())) {
            // C-M3：订单已关闭后渠道才通知成功——用户可能已付款，必须留下可对账的痕迹，不能静默当作重复
            log.warn("订单已关闭后收到成功回调，需人工核对渠道扣款: orderNo={}, status={}, externalId={}",
                    order.getOrderNo(), order.getStatus(), externalId);
            record(order.getOrderNo(), provider, externalId, true, payload.amount(), "REJECTED",
                    "订单已关闭(" + order.getStatus() + ")，需人工核对补发", rawBody);
            return;
        }
        int updated = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getOrderNo, order.getOrderNo())
                .eq(Order::getStatus, "PENDING")
                .set(Order::getStatus, "PAID")
                .set(Order::getPaidAt, LocalDateTime.now(clock))
                .set(Order::getProviderTradeNo, externalId));
        if (updated == 0) {
            record(order.getOrderNo(), provider, externalId, true, payload.amount(), "DUPLICATE", "并发重复回调", rawBody);
            return;
        }
        int durationDays = planService.require(order.getPlanCode()).durationDays();
        membershipService.extend(order.getUserId(), durationDays);
        record(order.getOrderNo(), provider, externalId, true, payload.amount(), "SUCCESS", null, rawBody);
    }

    private void record(String orderNo, String provider, String externalId, boolean signatureValid,
                        java.math.BigDecimal amount, String result, String failReason, String rawBody) {
        PaymentCallback callback = new PaymentCallback();
        callback.setOrderNo(orderNo == null ? "unknown" : orderNo);
        callback.setProvider(provider);
        callback.setExternalId(externalId);
        callback.setSignatureValid(signatureValid);
        callback.setAmount(amount);
        callback.setProcessingResult(result);
        callback.setFailReason(failReason);
        callback.setRawBody(rawBody);
        try {
            paymentCallbackMapper.insert(callback);
        } catch (DuplicateKeyException ex) {
            log.info("回调查询记录已存在（并发重投）: provider={}, externalId={}", provider, externalId);
        }
    }
}
