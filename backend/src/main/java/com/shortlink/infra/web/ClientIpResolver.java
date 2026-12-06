package com.shortlink.infra.web;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 客户端 IP 解析（C-H1）：
 * 仅当 TCP 对端（remoteAddr）属于配置的可信代理网段时，才读取 X-Forwarded-For 的最后一跳；
 * 否则一律使用 remoteAddr。防止两种极端：反代后全站共享一个限流桶、或盲目信任伪造头绕过限流。
 * 可信代理列表为空时行为与直接 getRemoteAddr() 完全一致。
 */
@Slf4j
@Component
public class ClientIpResolver {

    private final List<CidrRange> trustedProxies;

    public ClientIpResolver(@Value("${app.trusted-proxies:}") String trustedProxies) {
        this.trustedProxies = parse(trustedProxies);
    }

    public String resolve(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return "unknown";
        }
        if (trustedProxies.isEmpty() || !isTrusted(remoteAddr)) {
            return remoteAddr;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) {
            return remoteAddr;
        }
        // 最后一跳由最近一跳可信代理写入，前面的条目可被客户端伪造，不可采信
        String[] hops = forwarded.split(",");
        for (int i = hops.length - 1; i >= 0; i--) {
            String candidate = hops[i].trim();
            if (!candidate.isEmpty() && !"unknown".equalsIgnoreCase(candidate)) {
                return normalize(candidate);
            }
        }
        return remoteAddr;
    }

    private boolean isTrusted(String ip) {
        for (CidrRange range : trustedProxies) {
            if (range.contains(ip)) {
                return true;
            }
        }
        return false;
    }

    /** 去掉 IPv6 方括号 / 端口 / v4 映射前缀，便于限流 key 聚合。 */
    static String normalize(String ip) {
        String value = ip.trim();
        int bracket = value.indexOf(']');
        if (value.startsWith("[") && bracket > 0) {
            return value.substring(1, bracket);
        }
        int colon = value.indexOf(':');
        if (colon > 0 && value.indexOf(':', colon + 1) < 0) {
            return value.substring(0, colon);
        }
        if (value.startsWith("::ffff:") && value.indexOf('.', 7) > 0) {
            return value.substring(7);
        }
        return value;
    }

    private static List<CidrRange> parse(String csv) {
        List<CidrRange> ranges = new ArrayList<>();
        if (csv == null || csv.isBlank()) {
            return ranges;
        }
        for (String raw : csv.split(",")) {
            String cidr = raw.trim();
            if (cidr.isEmpty()) {
                continue;
            }
            try {
                ranges.add(CidrRange.parse(cidr));
            } catch (IllegalArgumentException ex) {
                log.warn("忽略无法解析的可信代理网段: {}", cidr);
            }
        }
        return ranges;
    }

    /** 轻量 CIDR 匹配（IPv4 / IPv6 均按字节前缀比较，不引入额外依赖）。 */
    record CidrRange(String literal, int prefixBits, boolean ipv6) {

        static CidrRange parse(String cidr) {
            String[] parts = cidr.split("/");
            String address = parts[0];
            boolean ipv6 = address.indexOf(':') >= 0;
            int bits = parts.length == 2 ? Integer.parseInt(parts[1]) : (ipv6 ? 128 : 32);
            if (parts.length > 2 || bits < 0 || bits > (ipv6 ? 128 : 32)) {
                throw new IllegalArgumentException(cidr);
            }
            return new CidrRange(address, bits, ipv6);
        }

        boolean contains(String ip) {
            String normalized = normalize(ip);
            if (ipv6 != (normalized.indexOf(':') >= 0)) {
                return false;
            }
            byte[] ipBytes = toBytes(normalized);
            byte[] netBytes = toBytes(literal);
            if (ipBytes == null || netBytes == null || ipBytes.length != netBytes.length) {
                return false;
            }
            int fullBytes = prefixBits / 8;
            int remainBits = prefixBits % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (ipBytes[i] != netBytes[i]) {
                    return false;
                }
            }
            if (remainBits == 0) {
                return true;
            }
            int mask = 0xFF << (8 - remainBits);
            return (ipBytes[fullBytes] & mask) == (netBytes[fullBytes] & mask);
        }

        private static byte[] toBytes(String ip) {
            try {
                return InetAddress.getByName(ip).getAddress();
            } catch (UnknownHostException ex) {
                return null;
            }
        }
    }
}
