package com.shortlink.membership.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shortlink.common.error.BizException;
import com.shortlink.link.service.RedirectCacheService;
import com.shortlink.membership.mapper.MembershipUserMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MembershipServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 4, 10, 0);

    private final MembershipUserMapper mapper = mock(MembershipUserMapper.class);
    private final RedirectCacheService cache = mock(RedirectCacheService.class);
    private final MembershipService service = new MembershipService(mapper, cache, clock());

    @Test
    void extendsFromCurrentExpiryWhenStillValid() {
        LocalDateTime current = NOW.plusDays(10);
        when(mapper.lockUser(1L)).thenReturn(1L);
        when(mapper.selectVipExpireAt(1L)).thenReturn(current);

        LocalDateTime result = service.extend(1L, 30);

        assertThat(result).isEqualTo(current.plusDays(30));
        ArgumentCaptor<LocalDateTime> captor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(mapper).updateVipExpireAt(eq(1L), captor.capture());
        assertThat(captor.getValue()).isEqualTo(current.plusDays(30));
        verify(cache).invalidateByUser(1L);
    }

    @Test
    void extendsFromNowWhenExpiredOrNeverVip() {
        when(mapper.lockUser(1L)).thenReturn(1L);
        when(mapper.selectVipExpireAt(1L)).thenReturn(NOW.minusDays(5));
        assertThat(service.extend(1L, 7)).isEqualTo(NOW.plusDays(7));

        when(mapper.selectVipExpireAt(1L)).thenReturn(null);
        assertThat(service.extend(1L, 30)).isEqualTo(NOW.plusDays(30));
    }

    @Test
    void rejectsNonPositiveDays() {
        assertThatThrownBy(() -> service.extend(1L, 0)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.extend(1L, -1)).isInstanceOf(BizException.class);
    }

    @Test
    void isVipDerivedFromExpireAt() {
        when(mapper.selectVipExpireAt(1L)).thenReturn(NOW.plusSeconds(1));
        assertThat(service.isVip(1L)).isTrue();
        when(mapper.selectVipExpireAt(1L)).thenReturn(NOW.minusSeconds(1));
        assertThat(service.isVip(1L)).isFalse();
        when(mapper.selectVipExpireAt(1L)).thenReturn(null);
        assertThat(service.isVip(1L)).isFalse();
    }

    private static Clock clock() {
        return Clock.fixed(Instant.parse("2026-12-04T02:00:00Z"), ZONE);
    }
}
