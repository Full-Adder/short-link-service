package com.shortlink.link.validation;

import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import java.net.URI;
import org.springframework.stereotype.Component;

/**
 * 目标地址校验（BR-08 / BR-09）：绝对地址、仅 http/https、≤2048 字符；不探测可达性（BR-10）。
 */
@Component
public class TargetUrlValidator {

    public String validate(String rawTargetUrl) {
        String targetUrl = rawTargetUrl == null ? null : rawTargetUrl.trim();
        if (targetUrl == null || targetUrl.isEmpty() || targetUrl.length() > 2048) {
            throw new BizException(ErrorCode.TARGET_URL_INVALID);
        }
        try {
            URI uri = URI.create(targetUrl);
            String scheme = uri.getScheme();
            if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                    || uri.getHost() == null) {
                throw new BizException(ErrorCode.TARGET_URL_INVALID);
            }
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.TARGET_URL_INVALID);
        }
        return targetUrl;
    }
}
