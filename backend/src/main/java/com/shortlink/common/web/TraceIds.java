package com.shortlink.common.web;

import org.slf4j.MDC;

import java.util.UUID;

/**
 * traceId 的生成与读取。traceId 只在一次请求内有效，通过 MDC 透传到日志与响应体。
 */
public final class TraceIds {

    public static final String HEADER = "X-Trace-Id";
    public static final String MDC_KEY = "traceId";

    private TraceIds() {
    }

    public static String generate() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    /**
     * 当前请求的 traceId；非请求线程（如异步任务）返回 null，由调用方决定是否补。
     */
    public static String current() {
        return MDC.get(MDC_KEY);
    }
}
