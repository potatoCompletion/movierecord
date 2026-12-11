package com.my.movierecord.spotlight.scheduler;

import com.my.movierecord.config.TimeConfig;
import com.my.movierecord.spotlight.service.SpotlightService;
import java.time.Clock;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 스포트라이트 캐시 사전 워밍 스케줄러.
 *
 * <p>매일 23:00에 실행되어 익일 스포트라이트를 미리 fetch·캐싱한다.
 * 자정 전 워밍으로 00:00 직후 접속 유저에게 cache miss 없이 즉시 응답한다.
 * 스케줄러가 SpotlightService 를 외부에서 호출하므로 @Cacheable 프록시가 정상 동작한다.
 *
 * <p>홈 요청과 달리 {@link SpotlightService#warmSpotlights} 를 불러, OMDb 서킷이 HALF_OPEN 이면 시험 호출을 쓴다.
 * 상세 화면 트래픽이 없어 서킷이 HALF_OPEN 에 머물러도 워밍이 매번 폴백하지 않게 하려는 것이다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SpotlightScheduler {

    private final SpotlightService spotlightService;
    /** Asia/Seoul. 23시·'내일'을 JVM 기본 시간대가 아니라 서비스 시간대로 센다. */
    private final Clock clock;

    /**
     * 매일 23:00:00(Asia/Seoul) 에 익일 스포트라이트를 사전 워밍한다.
     * 자정 전 워밍으로 00:00 직후 접속 유저에게 cache miss 없이 즉시 응답한다.
     */
    @Scheduled(cron = "0 0 23 * * *", zone = TimeConfig.ZONE)
    public void warmDailySpotlight() {
        LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
        log.info("[SpotlightScheduler] 익일({}) 스포트라이트 캐시 사전 워밍 시작", tomorrow);
        try {
            spotlightService.warmSpotlights(tomorrow);
            log.info("[SpotlightScheduler] 사전 워밍 완료");
        } catch (Exception e) {
            log.error("[SpotlightScheduler] 사전 워밍 실패: {}", e.getMessage(), e);
        }
    }
}
