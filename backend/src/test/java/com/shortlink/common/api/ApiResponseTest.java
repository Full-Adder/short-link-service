package com.shortlink.common.api;

import com.shortlink.common.web.TraceIds;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void successUsesZeroCodeAndCarriesTraceId() {
        MDC.put(TraceIds.MDC_KEY, "abcdef1234567890");

        ApiResponse<String> response = ApiResponse.success("payload");

        assertThat(response.code()).isZero();
        assertThat(response.message()).isEqualTo("success");
        assertThat(response.data()).isEqualTo("payload");
        assertThat(response.traceId()).isEqualTo("abcdef1234567890");
    }

    @Test
    void errorKeepsCodeMessageAndData() {
        MDC.put(TraceIds.MDC_KEY, "0123456789abcdef");

        ApiResponse<String> response = ApiResponse.error(4001, "参数校验失败", "detail");

        assertThat(response.code()).isEqualTo(4001);
        assertThat(response.message()).isEqualTo("参数校验失败");
        assertThat(response.data()).isEqualTo("detail");
        assertThat(response.traceId()).isEqualTo("0123456789abcdef");
    }

    @Test
    void traceIdIsNullOutsideRequest() {
        assertThat(ApiResponse.success(null).traceId()).isNull();
    }
}
