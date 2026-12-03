package com.shortlink.payment.controller;

import com.shortlink.common.api.ApiResponse;
import com.shortlink.payment.gateway.PaymentGateway;
import com.shortlink.payment.gateway.PaymentGatewayRegistry;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 启用中的支付渠道（T14 套餐/收银台只展示启用渠道；Q-04 配置启用）。
 */
@RestController
@RequestMapping("/api/v1/payment")
@RequiredArgsConstructor
public class PaymentChannelController {

    private static final Map<String, String> NAMES = Map.of(
            "VIRTUAL", "虚拟支付", "ALIPAY", "支付宝", "WECHAT", "微信支付");

    private final PaymentGatewayRegistry gatewayRegistry;

    @GetMapping("/channels")
    public ApiResponse<List<ChannelVO>> channels() {
        List<ChannelVO> channels = gatewayRegistry.enabledGateways().stream()
                .map(gateway -> new ChannelVO(gateway.provider(), NAMES.getOrDefault(gateway.provider(), gateway.provider())))
                .toList();
        return ApiResponse.success(channels);
    }

    public record ChannelVO(String provider, String name) {
    }
}
