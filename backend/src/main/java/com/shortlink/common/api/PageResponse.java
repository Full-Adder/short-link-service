package com.shortlink.common.api;

import java.util.List;

/**
 * 统一分页响应（API §1.1）：page 从 1 开始，size 默认 20、上限 100。
 */
public record PageResponse<T>(long page, long size, long total, List<T> list) {

    public static <T> PageResponse<T> of(long page, long size, long total, List<T> list) {
        return new PageResponse<>(page, size, total, list);
    }
}
