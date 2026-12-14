package com.my.movierecord.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 서비스 시간대. 날짜 계산(오늘·어제·D-day), 저장 시각(JPA auditing), 스케줄러가 모두 이 시간대를 쓴다.
 * 운영 컨테이너도 {@code TZ=Asia/Seoul}이지만, JVM 기본 시간대 설정 하나에 기대지 않도록 코드에서 정한다.
 */
@Configuration
public class TimeConfig {

    /** 서비스 시간대 ID. {@code @Scheduled(zone = ...)}처럼 상수가 필요한 곳에서 쓴다. */
    public static final String ZONE = "Asia/Seoul";

    @Bean
    public Clock clock() {
        return Clock.system(ZoneId.of(ZONE));
    }
}
