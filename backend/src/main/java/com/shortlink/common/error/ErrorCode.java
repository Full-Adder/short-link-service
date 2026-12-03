package com.shortlink.common.error;

import org.springframework.http.HttpStatus;

/**
 * 全站错误码。编码与 HTTP 状态码严格对应 docs/design/04.API接口设计.md §2.2，
 * 新增错误码时必须同时补文档与 {@code ErrorCodeTest} 的映射表。
 */
public enum ErrorCode {

    SYSTEM_ERROR(1000, HttpStatus.INTERNAL_SERVER_ERROR, "系统繁忙，请稍后重试"),
    SERVICE_UNAVAILABLE(1001, HttpStatus.SERVICE_UNAVAILABLE, "服务暂时不可用"),
    RATE_LIMITED(1002, HttpStatus.TOO_MANY_REQUESTS, "请求过于频繁，请稍后再试"),

    TOKEN_INVALID(2001, HttpStatus.UNAUTHORIZED, "登录状态已失效，请重新登录"),
    TOKEN_EXPIRED(2002, HttpStatus.UNAUTHORIZED, "登录已过期，请重新登录"),
    ACCOUNT_BANNED(2003, HttpStatus.FORBIDDEN, "账号已被封禁"),
    RESOURCE_NOT_FOUND(2004, HttpStatus.NOT_FOUND, "资源不存在或无权访问"),
    ADMIN_PERMISSION_REQUIRED(2005, HttpStatus.FORBIDDEN, "无管理员权限"),

    CODE_TAKEN(3001, HttpStatus.CONFLICT, "该短码已被占用"),
    CODE_RESERVED(3002, HttpStatus.BAD_REQUEST, "该短码为系统保留字，请换一个"),
    CODE_FORMAT_INVALID(3003, HttpStatus.BAD_REQUEST, "短码需为 8–20 位，且只含字母、数字、下划线、连字符"),
    POOL_FULL(3004, HttpStatus.FORBIDDEN, "短码池已满，开通 VIP 可获得更多池位"),
    LINK_NOT_FOUND(3005, HttpStatus.NOT_FOUND, "短链不存在"),
    LINK_EXPIRED(3006, HttpStatus.GONE, "短链已过期"),
    LINK_DELETED(3007, HttpStatus.GONE, "短链已删除"),
    LINK_STATE_CONFLICT(3008, HttpStatus.CONFLICT, "当前状态不允许该操作"),
    RENEW_WINDOW_CLOSED(3009, HttpStatus.UNPROCESSABLE_ENTITY, "尚未进入续期窗口"),
    RENEW_LIMIT_REACHED(3010, HttpStatus.UNPROCESSABLE_ENTITY, "续期次数已用完"),
    CUSTOM_CODE_VIP_ONLY(3011, HttpStatus.FORBIDDEN, "自定义短码为 VIP 专属能力"),
    PERMANENT_VIP_ONLY(3012, HttpStatus.FORBIDDEN, "「不过期」为 VIP 专属能力"),
    RENEW_NOT_SUPPORTED(3013, HttpStatus.UNPROCESSABLE_ENTITY, "该有效期档位不支持续期"),
    ORDER_NOT_FOUND(3014, HttpStatus.NOT_FOUND, "订单不存在"),
    ORDER_STATE_CONFLICT(3015, HttpStatus.CONFLICT, "当前订单状态不支持该操作"),
    CALLBACK_SIGNATURE_INVALID(3016, HttpStatus.BAD_REQUEST, "支付回调验签失败"),
    PAYMENT_AMOUNT_MISMATCH(3017, HttpStatus.BAD_REQUEST, "支付金额与订单不一致"),
    PERMANENT_RANDOM_ONLY(3018, HttpStatus.UNPROCESSABLE_ENTITY, "仅随机短链可转为永久"),
    VIP_DOWNGRADE_FORBIDDEN(3019, HttpStatus.UNPROCESSABLE_ENTITY, "新的到期时间必须晚于当前到期时间"),

    VALIDATION_FAILED(4001, HttpStatus.BAD_REQUEST, "参数校验失败"),
    TARGET_URL_INVALID(4002, HttpStatus.BAD_REQUEST, "目标地址不合法"),
    EMAIL_TAKEN(4003, HttpStatus.CONFLICT, "该邮箱已被注册"),
    BAD_CREDENTIALS(4004, HttpStatus.UNAUTHORIZED, "邮箱或密码不正确"),

    PAYMENT_CHANNEL_UNAVAILABLE(5001, HttpStatus.SERVICE_UNAVAILABLE, "支付渠道暂时不可用");

    private final int code;
    private final HttpStatus httpStatus;
    private final String message;

    ErrorCode(int code, HttpStatus httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }

    public int code() {
        return code;
    }

    public HttpStatus httpStatus() {
        return httpStatus;
    }

    public String message() {
        return message;
    }
}
