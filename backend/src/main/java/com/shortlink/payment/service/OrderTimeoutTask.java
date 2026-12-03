package com.shortlink.payment.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 30 分钟超时关单（D9 / BR-47 / Q-10 A）：每分钟低频补偿；查询时另有惰性置 TIMEOUT。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderTimeoutTask {

    private final OrderService orderService;

    @Scheduled(fixedDelay = 60_000)
    public void closeExpiredOrders() {
        int closed = orderService.closeAllExpired();
        if (closed > 0) {
            log.info("超时关单任务：关闭订单 {} 笔", closed);
        }
    }
}
