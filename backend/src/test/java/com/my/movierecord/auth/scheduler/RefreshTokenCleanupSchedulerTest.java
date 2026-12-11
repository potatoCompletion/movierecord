package com.my.movierecord.auth.scheduler;

import com.my.movierecord.auth.service.RefreshTokenCleanupService;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class RefreshTokenCleanupSchedulerTest {

    private final RefreshTokenCleanupService cleanupService = mock(RefreshTokenCleanupService.class);
    private final RefreshTokenCleanupScheduler scheduler = new RefreshTokenCleanupScheduler(cleanupService);

    @Test
    void 지금_시각을_기준으로_정리를_부른다() {
        LocalDateTime before = LocalDateTime.now();

        scheduler.purgeExpiredTokens();

        verify(cleanupService).purgeExpired(argThat(now -> !now.isBefore(before) && !now.isAfter(LocalDateTime.now())));
    }

    @Test
    void 정리가_실패해도_예외를_스케줄러_밖으로_던지지_않는다() {
        given(cleanupService.purgeExpired(any())).willThrow(new IllegalStateException("실패"));

        scheduler.purgeExpiredTokens();

        verify(cleanupService).purgeExpired(any());
    }

    @Test
    void 실행_시각은_설정의_cron_을_Asia_Seoul_기준으로_쓰고_기본값은_새벽_4시다() throws Exception {
        Scheduled scheduled = RefreshTokenCleanupScheduler.class.getMethod("purgeExpiredTokens")
                .getAnnotation(Scheduled.class);

        assertThat(scheduled.zone()).isEqualTo("Asia/Seoul");
        assertThat(scheduled.cron()).isEqualTo("${app.auth.refresh-token-cleanup.cron:0 0 4 * * *}");
    }
}
