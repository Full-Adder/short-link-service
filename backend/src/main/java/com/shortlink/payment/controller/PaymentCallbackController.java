package com.shortlink.payment.controller;

import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.payment.service.PaymentCallbackService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 支付回调（API #23）：不走 JWT；支付宝返回纯文本 success，微信 / virtual 返回 JSON。
 */
@RestController
@RequestMapping("/api/v1/payment/callback")
@RequiredArgsConstructor
public class PaymentCallbackController {

    private final PaymentCallbackService paymentCallbackService;

    @PostMapping("/{provider}")
    public ResponseEntity<?> callback(@PathVariable String provider, @RequestBody String rawBody) {
        boolean alipay = "ALIPAY".equalsIgnoreCase(provider);
        try {
            paymentCallbackService.handle(provider, rawBody);
            if (alipay) {
                return ResponseEntity.ok("success");
            }
            return ResponseEntity.ok(Map.of("code", 0));
        } catch (BizException ex) {
            if (alipay && ex.errorCode() != ErrorCode.RESOURCE_NOT_FOUND) {
                return ResponseEntity.badRequest().body("failure");
            }
            throw ex;
        }
    }
}
