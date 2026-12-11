package com.my.movierecord.config;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * JPA Auditing 설정.
 * @CreatedDate, @LastModifiedDate 등의 어노테이션으로 자동 관리되는
 * 타임스탬프를 활성화한다.
 *
 * <p>저장 시각은 {@link TimeConfig}의 {@link Clock}(Asia/Seoul) 기준 로컬 시각이다. 읽는 쪽(홈 API 등)도 같은 시간대로 해석하므로
 * JVM 기본 시간대가 달라도 저장과 읽기가 어긋나지 않는다. 운영(TZ=Asia/Seoul)에서는 예전(JVM 기본 시간대)과 같은 값이다.
 */
@Configuration
@EnableJpaAuditing(dateTimeProviderRef = JpaAuditingConfig.DATE_TIME_PROVIDER)
@Import(TimeConfig.class)
public class JpaAuditingConfig {

    static final String DATE_TIME_PROVIDER = "auditingDateTimeProvider";

    @Bean(DATE_TIME_PROVIDER)
    public DateTimeProvider auditingDateTimeProvider(Clock clock) {
        return () -> Optional.of(LocalDateTime.now(clock));
    }
}
