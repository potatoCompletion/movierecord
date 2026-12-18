package com.my.movierecord.auth.scheduler;

import com.my.movierecord.auth.service.RefreshTokenCleanupService;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class RefreshTokenCleanupSchedulerTest {

    private final RefreshTokenCleanupService cleanupService = mock(RefreshTokenCleanupService.class);
    /** KST 2026-12-11 04:00. UTC 로는 12-10 19:00 이라, 기준 시각이 JVM 시간대가 아니라 Clock(Asia/Seoul)을 따르는지 드러난다. */
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-10T19:00:00Z"), ZoneId.of("Asia/Seoul"));
    private final RefreshTokenCleanupScheduler scheduler = new RefreshTokenCleanupScheduler(cleanupService, clock);

    @Test
    void 서비스_Clock_의_지금_시각을_기준으로_정리를_부른다() {
        scheduler.purgeExpiredTokens();

        verify(cleanupService).purgeExpired(LocalDateTime.of(2026, 12, 11, 4, 0));
        verify(cleanupService).purgeOrphaned();
    }

    @Test
    void 정리가_실패해도_예외를_스케줄러_밖으로_던지지_않는다() {
        given(cleanupService.purgeExpired(any())).willThrow(new IllegalStateException("실패"));

        scheduler.purgeExpiredTokens();

        verify(cleanupService).purgeExpired(any());
        // 만료 정리가 실패해도 고아 정리는 따로 시도한다.
        verify(cleanupService).purgeOrphaned();
    }

    @Test
    void 고아_정리가_실패해도_예외를_스케줄러_밖으로_던지지_않는다() {
        given(cleanupService.purgeOrphaned()).willThrow(new IllegalStateException("실패"));

        scheduler.purgeExpiredTokens();

        verify(cleanupService).purgeOrphaned();
    }

    @Test
    void 실행_시각은_설정의_cron_을_Asia_Seoul_기준으로_쓰고_기본값은_새벽_4시다() throws Exception {
        Scheduled scheduled = RefreshTokenCleanupScheduler.class.getMethod("purgeExpiredTokens")
                .getAnnotation(Scheduled.class);

        assertThat(scheduled.zone()).isEqualTo("Asia/Seoul");
        assertThat(scheduled.cron()).isEqualTo("${app.auth.refresh-token-cleanup.cron:0 0 4 * * *}");
    }
}
