package com.shortlink.auth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.common.api.ApiResponse;
import com.shortlink.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;

/**
 * 安全过滤器 / 限流过滤器直接写统一响应体，避免绕过全局异常处理。
 */
public final class JsonErrorWriter {

    private JsonErrorWriter() {
    }

    public static void write(HttpServletResponse response, ObjectMapper objectMapper, ErrorCode code)
            throws IOException {
        response.setStatus(code.httpStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), ApiResponse.error(code.code(), code.message(), null));
    }
}
