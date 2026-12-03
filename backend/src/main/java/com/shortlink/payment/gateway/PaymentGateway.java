package com.shortlink.payment.gateway;

import com.shortlink.payment.entity.Order;
import java.util.Map;

/**
 * 支付网关抽象（D5）：业务只依赖接口；virtual / alipay / wechat 可同时注册、按配置启用。
 */
public interface PaymentGateway {

    String provider();

    boolean enabled();

    Map<String, Object> createPayParams(Order order);

    CallbackPayload parseCallback(String rawBody);
}
