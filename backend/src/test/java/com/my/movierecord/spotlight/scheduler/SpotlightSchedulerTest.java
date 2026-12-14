package com.my.movierecord.spotlight.scheduler;

import com.my.movierecord.config.TimeConfig;
import com.my.movierecord.spotlight.service.SpotlightService;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class SpotlightSchedulerTest {

    /** KST 2026-12-10 23:00 = UTC 14:00. UTC 로도 같은 날이지만, 아래 자정 직후 시각으로 JVM 시간대와 무관함을 본다. */
    private static final Clock AT_23_KST = Clock.fixed(Instant.parse("2026-12-10T14:00:00Z"), ZoneId.of("Asia/Seoul"));

    private final SpotlightService spotlightService = mock(SpotlightService.class);

    @Test
    void 워밍은_HALF_OPEN_시험_호출을_쓰는_워밍_경로로_익일을_계산하고_홈_경로는_부르지_않는다() {
        new SpotlightScheduler(spotlightService, AT_23_KST).warmDailySpotlight();

        verify(spotlightService).warmSpotlights(LocalDate.of(2026, 12, 11));
        verify(spotlightService, never()).getSpotlights(any());
    }

    @Test
    void 익일은_JVM_시간대가_아니라_Asia_Seoul_기준이다() {
        // KST 2026-12-11 00:30 = UTC 2026-12-10 15:30. UTC 로 계산하면 '내일'이 12-11 로 하루 어긋난다.
        Clock kstAfterMidnight = Clock.fixed(Instant.parse("2026-12-10T15:30:00Z"), ZoneId.of(TimeConfig.ZONE));

        new SpotlightScheduler(spotlightService, kstAfterMidnight).warmDailySpotlight();

        verify(spotlightService).warmSpotlights(LocalDate.of(2026, 12, 12));
    }

    @Test
    void 실행_시각은_Asia_Seoul_23시다() throws NoSuchMethodException {
        Method method = SpotlightScheduler.class.getMethod("warmDailySpotlight");
        Scheduled scheduled = method.getAnnotation(Scheduled.class);

        assertThat(scheduled.cron()).isEqualTo("0 0 23 * * *");
        assertThat(scheduled.zone()).isEqualTo("Asia/Seoul");
    }

    @Test
    void 워밍이_실패해도_예외를_스케줄러_밖으로_던지지_않는다() {
        given(spotlightService.warmSpotlights(any())).willThrow(new IllegalStateException("실패"));

        new SpotlightScheduler(spotlightService, AT_23_KST).warmDailySpotlight();

        verify(spotlightService).warmSpotlights(any());
    }
}
