package com.my.movierecord.config;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAccessor;
import java.util.TimeZone;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 저장 시각(@CreatedDate·@LastModifiedDate)이 JVM 기본 시간대가 아니라 서비스 Clock(Asia/Seoul) 기준인지 본다. */
class JpaAuditingConfigTest {

    @Test
    void JVM_시간대가_UTC_여도_저장_시각은_Asia_Seoul_로컬_시각이다() {
        TimeZone original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        try {
            // KST 2026-12-11 00:30 = UTC 2026-12-10 15:30
            Clock clock = Clock.fixed(Instant.parse("2026-12-10T15:30:00Z"), ZoneId.of(TimeConfig.ZONE));

            TemporalAccessor now = new JpaAuditingConfig().auditingDateTimeProvider(clock).getNow().orElseThrow();

            assertThat(LocalDateTime.from(now)).isEqualTo(LocalDateTime.of(2026, 12, 11, 0, 30));
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void 서비스_Clock_은_Asia_Seoul_이다() {
        assertThat(new TimeConfig().clock().getZone()).isEqualTo(ZoneId.of("Asia/Seoul"));
    }
}
