package com.shortlink.infra.cache;

/**
 * Redis key 规范（D-07）：统一 sl: 命名空间。
 * 任何业务代码都必须通过本类构造 key，禁止散落硬编码。
 */
public final class RedisKeys {

    public static final String NAMESPACE = "sl:";
    public static final String LINK_PREFIX = NAMESPACE + "link:";
    public static final String USER_LINKS_PREFIX = NAMESPACE + "ulinks:";
    public static final String USER_TOKEN_VERSION_PREFIX = NAMESPACE + "user:tv:";
    public static final String DEDUPE_PREFIX = NAMESPACE + "dedupe:";
    public static final String RATE_LIMIT_PREFIX = NAMESPACE + "rl:";
    public static final String CLICK_EVENT_PREFIX = NAMESPACE + "click:evt:";
    public static final String CLICK_RESET_PREFIX = NAMESPACE + "click:reset:";

    private RedisKeys() {
    }

    /** 短链跳转缓存快照。 */
    public static String link(String code) {
        return LINK_PREFIX + code;
    }

    /** 用户名下短码集合，用于封禁 / 会员变更时批量失效。 */
    public static String userLinks(long userId) {
        return USER_LINKS_PREFIX + userId;
    }

    /** 令牌版本号缓存（D8，TTL 30 分钟）。 */
    public static String userTokenVersion(long userId) {
        return USER_TOKEN_VERSION_PREFIX + userId;
    }

    /** 创建短链 5 秒轻量去重（A1）。 */
    public static String dedupe(long userId, String targetUrlSha256) {
        return DEDUPE_PREFIX + userId + ":" + targetUrlSha256;
    }

    /** 限流计数（D7 / D-08）。 */
    public static String rateLimit(String dimension, String key) {
        return RATE_LIMIT_PREFIX + dimension + ":" + key;
    }

    /** 点击事件消费去重（D6）。 */
    public static String clickEvent(String eventId) {
        return CLICK_EVENT_PREFIX + eventId;
    }

    /** 池位复用后的点击清零标记（D-10）。 */
    public static String clickReset(long linkId) {
        return CLICK_RESET_PREFIX + linkId;
    }
}
