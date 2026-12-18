package com.my.movierecord.auth.scheduler;

import com.my.movierecord.auth.service.RefreshTokenCleanupService;
import com.my.movierecord.config.TimeConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * 만료된 리프레시 토큰 행과 사용자 행이 없는 토큰 행(탈퇴와 동시에 진행된 재발급이 남긴 것)을 매일 새벽(기본 04:00, Asia/Seoul)에 지운다.
 *
 * <p>운영은 앱 인스턴스가 하나라 분산 잠금을 두지 않는다. 두 인스턴스가 동시에 돌아도 같은 조건의 삭제라 결과가 같다(각자 지운 행 수만
 * 나뉜다). 로그에는 지운 행 수만 남기고 토큰 값·사용자 정보는 남기지 않는다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class RefreshTokenCleanupScheduler {

    private final RefreshTokenCleanupService cleanupService;
    private final Clock clock;

    @Scheduled(cron = "${app.auth.refresh-token-cleanup.cron:0 0 4 * * *}", zone = TimeConfig.ZONE)
    public void purgeExpiredTokens() {
        try {
            // expires_at 은 TokenService 가 서비스 Clock(Asia/Seoul)으로 쓰므로 같은 Clock 으로 기준 시각을 잡는다.
            int deleted = cleanupService.purgeExpired(LocalDateTime.now(clock));
            log.info("[RefreshTokenCleanup] 만료된 리프레시 토큰 {}행 삭제", deleted);
        } catch (Exception e) {
            log.error("[RefreshTokenCleanup] 만료된 리프레시 토큰 삭제 실패: {}", e.getMessage(), e);
        }
        // 만료 정리가 실패해도 고아 정리는 따로 시도한다.
        try {
            int orphaned = cleanupService.purgeOrphaned();
            log.info("[RefreshTokenCleanup] 사용자가 없는 리프레시 토큰 {}행 삭제", orphaned);
        } catch (Exception e) {
            log.error("[RefreshTokenCleanup] 사용자가 없는 리프레시 토큰 삭제 실패: {}", e.getMessage(), e);
        }
    }
}
