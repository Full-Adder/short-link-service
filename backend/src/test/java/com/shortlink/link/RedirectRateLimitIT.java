package com.shortlink.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * T09 验收：跳转 IP 限流（测试阈值 2 次/秒）→ 429，空响应体。
 */
@SpringBootTest(properties = {
        "sl.rate-limit.rules.redirect.limit=2",
        "sl.rate-limit.rules.redirect.window=PT1S",
        "sl.rate-limit.rules.redirect.dimension=IP"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RedirectRateLimitIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private final String clientIp = "10." + ThreadLocalRandom.current().nextInt(1, 250) + "."
            + ThreadLocalRandom.current().nextInt(1, 250) + "." + ThreadLocalRandom.current().nextInt(1, 250);

    @Test
    void redirectIsRateLimitedPerIp() throws Exception {
        assertThat(redirect("t09rl000001").getResponse().getStatus()).isEqualTo(404);
        assertThat(redirect("t09rl000002").getResponse().getStatus()).isEqualTo(404);

        var limited = redirect("t09rl000003");
        assertThat(limited.getResponse().getStatus()).isEqualTo(429);
        assertThat(limited.getResponse().getHeader("Retry-After")).isEqualTo("1");
        assertThat(limited.getResponse().getContentAsString()).isEmpty();
    }

    private org.springframework.test.web.servlet.MvcResult redirect(String code) throws Exception {
        return mockMvc.perform(get("/" + code).with(request -> {
                    request.setRemoteAddr(clientIp);
                    return request;
                }))
                .andReturn();
    }
}
