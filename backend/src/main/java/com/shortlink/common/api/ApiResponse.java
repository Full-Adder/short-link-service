package com.shortlink.common.api;

import com.shortlink.common.web.TraceIds;

/**
 * 统一响应包装。对外契约：{code, message, data, traceId}；成功时 code=0。
 */
public record ApiResponse<T>(int code, String message, T data, String traceId) {

    public static final int SUCCESS_CODE = 0;
    public static final String SUCCESS_MESSAGE = "success";

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(SUCCESS_CODE, SUCCESS_MESSAGE, data, TraceIds.current());
    }

    public static <T> ApiResponse<T> error(int code, String message, T data) {
        return new ApiResponse<>(code, message, data, TraceIds.current());
    }
}
