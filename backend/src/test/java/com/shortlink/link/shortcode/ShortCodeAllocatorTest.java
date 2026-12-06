package com.shortlink.link.shortcode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;

class ShortCodeAllocatorTest {

    private final ShortCodeGenerator generator = mock(ShortCodeGenerator.class);
    private final CustomCodeValidator validator = mock(CustomCodeValidator.class);
    private final ShortCodeAllocator allocator = new ShortCodeAllocator(generator, validator);
    private final Logger allocatorLogger = (Logger) LoggerFactory.getLogger(ShortCodeAllocator.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void attachAppender() {
        appender.start();
        allocatorLogger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        allocatorLogger.detachAppender(appender);
    }

    @Test
    void retriesOnConflictAndSucceeds() {
        when(generator.generate()).thenReturn("code0001", "code0002");

        String result = allocator.allocate(code -> {
            if ("code0001".equals(code)) {
                throw new DuplicateKeyException("duplicate");
            }
            return code;
        });

        assertThat(result).isEqualTo("code0002");
        verify(generator, times(2)).generate();
    }

    /** C-M15' 回归：随机码命中保留字时必须重新生成，不得落到路由前缀上。 */
    @Test
    void skipsReservedRandomCodes() {
        when(generator.generate()).thenReturn("actuator1", "finecode");
        org.mockito.Mockito.when(validator.isReserved("actuator1")).thenReturn(true);
        org.mockito.Mockito.when(validator.isReserved("finecode")).thenReturn(false);

        String result = allocator.allocate(code -> code);

        assertThat(result).isEqualTo("finecode");
        verify(generator, org.mockito.Mockito.times(2)).generate();
    }

    @Test
    void givesUpAfterFiveConflictsWithSystemErrorAndErrorLog() {
        when(generator.generate()).thenReturn("dup0001", "dup0002", "dup0003", "dup0004", "dup0005");

        assertThatThrownBy(() -> allocator.allocate(code -> {
            throw new DuplicateKeyException("duplicate");
        })).isInstanceOfSatisfying(BizException.class,
                ex -> assertThat(ex.errorCode()).isEqualTo(ErrorCode.SYSTEM_ERROR));

        verify(generator, times(ShortCodeAllocator.MAX_ATTEMPTS)).generate();
        assertThat(appender.list)
                .anySatisfy(event -> {
                    assertThat(event.getLevel()).isEqualTo(Level.ERROR);
                    assertThat(event.getFormattedMessage()).contains("随机短码连续冲突");
                });
    }
}
