package com.my.movierecord.spotlight.scheduler;

import com.my.movierecord.spotlight.service.SpotlightService;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class SpotlightSchedulerTest {

    private final SpotlightService spotlightService = mock(SpotlightService.class);
    private final SpotlightScheduler scheduler = new SpotlightScheduler(spotlightService);

    @Test
    void 워밍은_HALF_OPEN_시험_호출을_쓰는_워밍_경로로_익일을_계산하고_홈_경로는_부르지_않는다() {
        LocalDate before = LocalDate.now().plusDays(1);

        scheduler.warmDailySpotlight();

        // 자정을 넘기는 순간에 돌아도 흔들리지 않도록 실행 전후의 '내일' 중 하나면 된다.
        verify(spotlightService).warmSpotlights(argThat(
                d -> d.equals(before) || d.equals(LocalDate.now().plusDays(1))));
        verify(spotlightService, never()).getSpotlights(any());
    }

    @Test
    void 워밍이_실패해도_예외를_스케줄러_밖으로_던지지_않는다() {
        given(spotlightService.warmSpotlights(any())).willThrow(new IllegalStateException("실패"));

        scheduler.warmDailySpotlight();

        verify(spotlightService).warmSpotlights(any());
    }
}
