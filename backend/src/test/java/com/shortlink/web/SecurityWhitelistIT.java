package com.shortlink.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * C-M11 回归：anyRequest().permitAll() 收紧后，
 * 跳转入口 /{code}、健康检查仍公开；其余非白名单路径必须 401，而不是裸奔。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityWhitelistIT {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void redirectEntryAndHealthRemainPublic() throws Exception {
        assertThat(mockMvc.perform(get("/someUnknownCode")).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mockMvc.perform(get("/actuator/health")).andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    /**
     * 收紧语义（C-M11）：
     * - 单段路径天然是跳转路由 /{code}，不存在即 404（设计固有，不算裸奔）
     * - 多段且非白名单的路径（未来新增的 /internal/x、/api/v2/x 等）必须 401，而不是 permitAll 裸奔
     * - /actuator 未暴露的端点返回 404 而非 401，不泄露端点存在性
     */
    @Test
    void nonWhitelistedPathsRequireAuthentication() throws Exception {
        for (String path : new String[] {"/internal/x", "/api/v2/anything", "/manage/restart"}) {
            MvcResult result = mockMvc.perform(get(path)).andReturn();
            assertThat(result.getResponse().getStatus())
                    .as("GET %s 应被要求鉴权", path)
                    .isEqualTo(401);
        }
        assertThat(mockMvc.perform(get("/internal")).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mockMvc.perform(get("/actuator/env")).andReturn().getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void redirectEntryOnlyAllowsGet() throws Exception {
        MvcResult post = mockMvc.perform(post("/someUnknownCode")).andReturn();
        // POST /{code} 不再匹配 GET 白名单，落入 authenticated
        assertThat(post.getResponse().getStatus()).isEqualTo(401);
    }
}
