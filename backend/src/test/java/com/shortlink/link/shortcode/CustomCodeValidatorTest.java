package com.shortlink.link.shortcode;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import java.util.List;
import org.junit.jupiter.api.Test;

class CustomCodeValidatorTest {

    private final CustomCodeValidator validator = validator();

    @Test
    void acceptsCustomCodesWithinRules() {
        assertThatCode(() -> validator.validate("Promo2024")).doesNotThrowAnyException();
        assertThatCode(() -> validator.validate("a".repeat(8))).doesNotThrowAnyException();
        assertThatCode(() -> validator.validate("a".repeat(20))).doesNotThrowAnyException();
        assertThatCode(() -> validator.validate("promo_2024-x")).doesNotThrowAnyException();
    }

    @Test
    void rejectsWrongLengthOrIllegalCharacters() {
        assertBizError(() -> validator.validate("short7x"), ErrorCode.CODE_FORMAT_INVALID);
        assertBizError(() -> validator.validate("a".repeat(21)), ErrorCode.CODE_FORMAT_INVALID);
        assertBizError(() -> validator.validate("bad.code"), ErrorCode.CODE_FORMAT_INVALID);
        assertBizError(() -> validator.validate("中文短码2024"), ErrorCode.CODE_FORMAT_INVALID);
        assertBizError(() -> validator.validate("has space"), ErrorCode.CODE_FORMAT_INVALID);
    }

    @Test
    void rejectsReservedCodesIgnoringCase() {
        assertBizError(() -> validator.validate("actuator"), ErrorCode.CODE_RESERVED);
        assertBizError(() -> validator.validate("ACTUATOR"), ErrorCode.CODE_RESERVED);
        assertBizError(() -> validator.validate("api-docs"), ErrorCode.CODE_RESERVED);
        assertBizError(() -> validator.validate("Dashboard"), ErrorCode.CODE_RESERVED);
    }

    private static CustomCodeValidator validator() {
        ShortCodeProperties properties = new ShortCodeProperties();
        properties.setReservedCodes(List.of("actuator", "api-docs", "dashboard"));
        return new CustomCodeValidator(properties);
    }

    private static void assertBizError(Runnable runnable, ErrorCode expected) {
        assertThatThrownBy(runnable::run)
                .isInstanceOfSatisfying(BizException.class,
                        ex -> org.assertj.core.api.Assertions.assertThat(ex.errorCode()).isEqualTo(expected));
    }
}
