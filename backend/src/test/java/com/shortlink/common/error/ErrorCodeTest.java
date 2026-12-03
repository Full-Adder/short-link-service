package com.shortlink.common.error;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误码是前后端契约，用表驱动锁死「code → HTTP 状态」的映射，防止无意改动。
 */
class ErrorCodeTest {

    /** 与 docs/design/04.API接口设计.md §2.2 逐行对应。 */
    private static final Map<Integer, HttpStatus> EXPECTED = Map.ofEntries(
            Map.entry(1000, HttpStatus.INTERNAL_SERVER_ERROR),
            Map.entry(1001, HttpStatus.SERVICE_UNAVAILABLE),
            Map.entry(1002, HttpStatus.TOO_MANY_REQUESTS),
            Map.entry(2001, HttpStatus.UNAUTHORIZED),
            Map.entry(2002, HttpStatus.UNAUTHORIZED),
            Map.entry(2003, HttpStatus.FORBIDDEN),
            Map.entry(2004, HttpStatus.NOT_FOUND),
            Map.entry(2005, HttpStatus.FORBIDDEN),
            Map.entry(3001, HttpStatus.CONFLICT),
            Map.entry(3002, HttpStatus.BAD_REQUEST),
            Map.entry(3003, HttpStatus.BAD_REQUEST),
            Map.entry(3004, HttpStatus.FORBIDDEN),
            Map.entry(3005, HttpStatus.NOT_FOUND),
            Map.entry(3006, HttpStatus.GONE),
            Map.entry(3007, HttpStatus.GONE),
            Map.entry(3008, HttpStatus.CONFLICT),
            Map.entry(3009, HttpStatus.UNPROCESSABLE_ENTITY),
            Map.entry(3010, HttpStatus.UNPROCESSABLE_ENTITY),
            Map.entry(3011, HttpStatus.FORBIDDEN),
            Map.entry(3012, HttpStatus.FORBIDDEN),
            Map.entry(3013, HttpStatus.UNPROCESSABLE_ENTITY),
            Map.entry(3014, HttpStatus.NOT_FOUND),
            Map.entry(3015, HttpStatus.CONFLICT),
            Map.entry(3016, HttpStatus.BAD_REQUEST),
            Map.entry(3017, HttpStatus.BAD_REQUEST),
            Map.entry(3018, HttpStatus.UNPROCESSABLE_ENTITY),
            Map.entry(3019, HttpStatus.UNPROCESSABLE_ENTITY),
            Map.entry(4001, HttpStatus.BAD_REQUEST),
            Map.entry(4002, HttpStatus.BAD_REQUEST),
            Map.entry(4003, HttpStatus.CONFLICT),
            Map.entry(4004, HttpStatus.UNAUTHORIZED),
            Map.entry(5001, HttpStatus.SERVICE_UNAVAILABLE)
    );

    @Test
    void hasExactlyTheDocumentedCodes() {
        List<Integer> actual = Arrays.stream(ErrorCode.values()).map(ErrorCode::code).sorted().toList();
        assertThat(actual).containsExactlyInAnyOrderElementsOf(EXPECTED.keySet());
    }

    @Test
    void everyCodeMapsToDocumentedHttpStatus() {
        for (ErrorCode errorCode : ErrorCode.values()) {
            assertThat(errorCode.httpStatus())
                    .as("code=%d", errorCode.code())
                    .isEqualTo(EXPECTED.get(errorCode.code()));
        }
    }

    @Test
    void everyCodeHasNonBlankMessage() {
        for (ErrorCode errorCode : ErrorCode.values()) {
            assertThat(errorCode.message()).as("code=%d", errorCode.code()).isNotBlank();
        }
    }

    @Test
    void codesAreUniqueAndNamesAreUnique() {
        var codes = Arrays.stream(ErrorCode.values()).map(ErrorCode::code).toList();
        var names = Arrays.stream(ErrorCode.values()).map(Enum::name).toList();
        assertThat(codes).doesNotHaveDuplicates();
        assertThat(names).doesNotHaveDuplicates();
        assertThat(codes.stream().collect(Collectors.toSet())).hasSize(32);
    }
}
