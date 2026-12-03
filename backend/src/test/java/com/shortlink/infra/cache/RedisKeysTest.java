package com.shortlink.infra.cache;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RedisKeysTest {

    @Test
    void buildsKeysPerD07() {
        assertThat(RedisKeys.link("Promo")).isEqualTo("sl:link:Promo");
        assertThat(RedisKeys.userLinks(1001L)).isEqualTo("sl:ulinks:1001");
        assertThat(RedisKeys.userTokenVersion(1001L)).isEqualTo("sl:user:tv:1001");
        assertThat(RedisKeys.dedupe(1001L, "abc123")).isEqualTo("sl:dedupe:1001:abc123");
        assertThat(RedisKeys.rateLimit("login", "1.2.3.4")).isEqualTo("sl:rl:login:1.2.3.4");
        assertThat(RedisKeys.clickEvent("evt-1")).isEqualTo("sl:click:evt:evt-1");
        assertThat(RedisKeys.clickReset(1024L)).isEqualTo("sl:click:reset:1024");
    }
}
