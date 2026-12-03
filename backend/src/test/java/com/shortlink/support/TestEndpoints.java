package com.shortlink.support;

import com.shortlink.common.api.ApiResponse;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 仅测试用：产生各类响应，验证统一响应体与异常映射。不会进入主应用。
 */
@RestController
@Validated
@RequestMapping("/__test__")
public class TestEndpoints {

    @GetMapping("/ok")
    public ApiResponse<Map<String, Object>> ok() {
        return ApiResponse.success(Map.of("pong", true));
    }

    @GetMapping("/biz")
    public ApiResponse<Void> biz() {
        throw new BizException(ErrorCode.CODE_TAKEN);
    }

    @GetMapping("/boom")
    public ApiResponse<Void> boom() {
        throw new IllegalStateException("db password=secret, /internal/path");
    }

    @PostMapping("/validate")
    public ApiResponse<Void> validate(@Valid @RequestBody CreateRequest request) {
        return ApiResponse.success(null);
    }

    @GetMapping("/time")
    public ApiResponse<Map<String, Object>> time() {
        return ApiResponse.success(Map.of("at", LocalDateTime.of(2026, 12, 4, 0, 20, 0)));
    }

    @GetMapping("/param")
    public ApiResponse<Map<String, Object>> param(@org.springframework.web.bind.annotation.RequestParam @Min(1) int n) {
        return ApiResponse.success(Map.of("n", n));
    }

    @PostMapping("/echo-time")
    public ApiResponse<Map<String, Object>> echoTime(@RequestBody TimeRequest request) {
        return ApiResponse.success(Map.of("at", request.at()));
    }

    public record CreateRequest(@NotBlank(message = "targetUrl 不能为空") String targetUrl) {
    }

    public record TimeRequest(LocalDateTime at) {
    }
}
