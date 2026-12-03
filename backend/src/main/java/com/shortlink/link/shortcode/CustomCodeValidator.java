package com.shortlink.link.shortcode;

import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 自定义短码校验（BR-04 / BR-05）：
 * 8–20 位、仅 A-Z a-z 0-9 _ -；命中保留字（忽略大小写）返回 3002，格式不符返回 3003。
 */
@Component
public class CustomCodeValidator {

    private static final Pattern FORMAT = Pattern.compile("^[A-Za-z0-9_-]{8,20}$");

    private final Set<String> reservedCodes = new HashSet<>();

    public CustomCodeValidator(ShortCodeProperties properties) {
        for (String code : properties.getReservedCodes()) {
            if (code != null && !code.isBlank()) {
                reservedCodes.add(code.trim().toLowerCase(Locale.ROOT));
            }
        }
    }

    public void validate(String code) {
        if (code == null || !FORMAT.matcher(code).matches()) {
            throw new BizException(ErrorCode.CODE_FORMAT_INVALID);
        }
        if (reservedCodes.contains(code.toLowerCase(Locale.ROOT))) {
            throw new BizException(ErrorCode.CODE_RESERVED);
        }
    }

    public boolean isReserved(String code) {
        return code != null && reservedCodes.contains(code.toLowerCase(Locale.ROOT));
    }
}
