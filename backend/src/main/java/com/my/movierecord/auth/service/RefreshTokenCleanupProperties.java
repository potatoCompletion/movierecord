package com.my.movierecord.auth.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * 만료된 리프레시 토큰 행 정리({@link RefreshTokenCleanupService}) 설정. 실행 시각은
 * {@code RefreshTokenCleanupScheduler}의 {@code @Scheduled}가 같은 접두사의 {@code cron} 키에서 읽는다.
 *
 * @param retention 만료 시각이 지난 뒤 행을 남겨 두는 기간. 이 기간이 지난 행만 지운다. 0 이하이면 기동이 실패한다(음수는 아직
 *                  만료되지 않은 토큰까지 지워 로그인을 끊는다).
 * @param batchSize 한 트랜잭션에서 지우는 최대 행 수. 1 이상.
 */
@ConfigurationProperties("app.auth.refresh-token-cleanup")
public record RefreshTokenCleanupProperties(
        @DefaultValue("7d") Duration retention,
        @DefaultValue("500") int batchSize) {

    public RefreshTokenCleanupProperties {
        if (retention == null || retention.isNegative() || retention.isZero()) {
            throw new IllegalArgumentException("app.auth.refresh-token-cleanup.retention 은 0 보다 커야 한다: " + retention);
        }
        if (batchSize < 1) {
            throw new IllegalArgumentException("app.auth.refresh-token-cleanup.batch-size 는 1 이상이어야 한다: " + batchSize);
        }
    }
}
