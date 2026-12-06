package com.shortlink.infra.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * C-H1 回归：限流 / 会话 IP 必须在可信代理后面才读转发头，否则以 TCP 对端为准。
 */
class ClientIpResolverTest {

    private static final String PROXY = "10.0.0.1";

    @Test
    void withoutTrustedProxiesUsesRemoteAddrEvenIfHeaderPresent() {
        ClientIpResolver resolver = new ClientIpResolver("");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(PROXY);
        request.addHeader("X-Forwarded-For", "203.0.113.5");
        assertThat(resolver.resolve(request)).isEqualTo(PROXY);
    }

    @Test
    void trustedProxyReadsLastHopOfForwardedFor() {
        ClientIpResolver resolver = new ClientIpResolver("10.0.0.0/8,127.0.0.1");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(PROXY);
        // 前面的跳可被客户端伪造，只能采信最后一跳
        request.addHeader("X-Forwarded-For", "1.1.1.1, 203.0.113.5");
        assertThat(resolver.resolve(request)).isEqualTo("203.0.113.5");
    }

    @Test
    void untrustedCallerCannotSpoofForwardedFor() {
        ClientIpResolver resolver = new ClientIpResolver("10.0.0.0/8");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("198.51.100.9");
        request.addHeader("X-Forwarded-For", "203.0.113.5");
        assertThat(resolver.resolve(request)).isEqualTo("198.51.100.9");
    }

    @Test
    void trustedProxyWithoutHeaderFallsBackToRemoteAddr() {
        ClientIpResolver resolver = new ClientIpResolver("10.0.0.0/8");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(PROXY);
        assertThat(resolver.resolve(request)).isEqualTo(PROXY);
    }

    @Test
    void ipv6MappedAndBracketedFormsAreNormalized() {
        assertThat(ClientIpResolver.CidrRange.parse("10.0.0.0/8").contains("10.1.2.3")).isTrue();
        assertThat(ClientIpResolver.CidrRange.parse("10.0.0.0/8").contains("11.1.2.3")).isFalse();
        assertThat(ClientIpResolver.CidrRange.parse("127.0.0.1/32").contains("127.0.0.1")).isTrue();
        assertThat(ClientIpResolver.CidrRange.parse("10.0.0.0/8").contains("::1")).isFalse();
        assertThat(ClientIpResolver.CidrRange.parse("127.0.0.1/32").contains("127.0.0.2")).isFalse();
    }
}
