package com.shortlink.web;

import com.shortlink.common.web.TraceIds;
import com.shortlink.support.TestEndpoints;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestEndpoints.class)
@ActiveProfiles("test")
class WebErrorHandlingIT {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void successResponseHasEnvelopeAndTraceId() throws Exception {
        MvcResult result = mockMvc.perform(get("/__test__/ok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("success"))
                .andExpect(jsonPath("$.data.pong").value(true))
                .andExpect(header().exists(TraceIds.HEADER))
                .andReturn();

        String headerTraceId = result.getResponse().getHeader(TraceIds.HEADER);
        String body = result.getResponse().getContentAsString();
        assertThat(headerTraceId).hasSize(16);
        assertThat(body).contains("\"traceId\":\"" + headerTraceId + "\"");
    }

    @Test
    void incomingTraceIdIsReused() throws Exception {
        String traceId = "abcdef1234567890";
        mockMvc.perform(get("/__test__/ok").header(TraceIds.HEADER, traceId))
                .andExpect(status().isOk())
                .andExpect(header().string(TraceIds.HEADER, traceId))
                .andExpect(jsonPath("$.traceId").value(traceId));
    }

    @Test
    void illegalTraceIdIsReplaced() throws Exception {
        MvcResult result = mockMvc.perform(get("/__test__/ok").header(TraceIds.HEADER, "bad value with spaces"))
                .andExpect(status().isOk())
                .andReturn();

        String headerTraceId = result.getResponse().getHeader(TraceIds.HEADER);
        assertThat(headerTraceId).isNotEqualTo("bad value with spaces").hasSize(16);
    }

    @Test
    void bizExceptionMapsToDocumentedCodeAndHttpStatus() throws Exception {
        mockMvc.perform(get("/__test__/biz"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(3001))
                .andExpect(jsonPath("$.message").value("该短码已被占用"))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void validationFailureReturns4001WithFieldErrors() throws Exception {
        mockMvc.perform(post("/__test__/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUrl\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4001))
                .andExpect(jsonPath("$.message").value("参数校验失败"))
                .andExpect(jsonPath("$.data.errors[0].field").value("targetUrl"))
                .andExpect(jsonPath("$.data.errors[0].message").value("targetUrl 不能为空"));
    }

    @Test
    void unexpectedExceptionHidesInternals() throws Exception {
        MvcResult result = mockMvc.perform(get("/__test__/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(1000))
                .andExpect(jsonPath("$.message").value("系统繁忙，请稍后重试"))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).doesNotContain("secret").doesNotContain("internal/path").doesNotContain("Exception");
    }

    /**
     * C-M11 收紧后：
     * - 单段路径一律视为短码走跳转路由，不存在即 404 空体（Q-07 B）
     * - 已放行的静态资源路径不存在 → NoResourceFoundException → 404 JSON 包装体（不暴露服务端结构）
     * - 多段且无对应 handler 的路径不再默认放行，而是 401（JSON 包装体，由 entryPoint 写出）
     */
    @Test
    void unknownPathReturns404WithEnvelope() throws Exception {
        mockMvc.perform(get("/not-exists"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/static/no-such-file.js"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(2004));
        mockMvc.perform(get("/not-exists/path"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));
    }

    @Test
    void dateTimeIsSerializedWithOffset() throws Exception {
        mockMvc.perform(get("/__test__/time"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.at").value("2026-12-04T00:20:00+08:00"));
    }

    @Test
    void constraintViolationOnParamReturns4001() throws Exception {
        mockMvc.perform(get("/__test__/param").param("n", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4001))
                .andExpect(jsonPath("$.data.errors[0].field").value("n"));
    }

    @Test
    void malformedBodyReturns4001() throws Exception {
        mockMvc.perform(post("/__test__/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4001))
                .andExpect(jsonPath("$.data.errors[0].field").value("request"));
    }

    @Test
    void methodNotAllowedReturns404Envelope() throws Exception {
        mockMvc.perform(post("/__test__/ok"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(2004));
    }

    @Test
    void offsetDateTimeIsConvertedToServerZone() throws Exception {
        mockMvc.perform(post("/__test__/echo-time")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"at\":\"2026-12-03T16:20:00Z\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.at").value("2026-12-04T00:20:00+08:00"));
    }

    @Test
    void localDateTimeWithoutOffsetIsAccepted() throws Exception {
        mockMvc.perform(post("/__test__/echo-time")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"at\":\"2026-12-04T00:20:00\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.at").value("2026-12-04T00:20:00+08:00"));
    }
}
