package com.my.movierecord.auth.service;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RefreshTokenCleanupPropertiesTest {

    private static final String PREFIX = "app.auth.refresh-token-cleanup";

    @Test
    void 설정이_없으면_코드_기본값_보관_7일_묶음_500행이다() {
        RefreshTokenCleanupProperties properties = bind(Map.of());

        assertThat(properties.retention()).isEqualTo(Duration.ofDays(7));
        assertThat(properties.batchSize()).isEqualTo(500);
    }

    @Test
    void 설정값으로_바꿀_수_있다() {
        RefreshTokenCleanupProperties properties = bind(Map.of(PREFIX + ".retention", "3d", PREFIX + ".batch-size", "50"));

        assertThat(properties.retention()).isEqualTo(Duration.ofDays(3));
        assertThat(properties.batchSize()).isEqualTo(50);
    }

    @Test
    void 보관_기간이_0_이하이면_만료_전_토큰을_지우지_않도록_거부한다() {
        assertThatThrownBy(() -> new RefreshTokenCleanupProperties(Duration.ZERO, 500))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RefreshTokenCleanupProperties(Duration.ofDays(-1), 500))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 묶음_크기가_1_미만이면_거부한다() {
        assertThatThrownBy(() -> new RefreshTokenCleanupProperties(Duration.ofDays(7), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static RefreshTokenCleanupProperties bind(Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values))
                .bindOrCreate(PREFIX, RefreshTokenCleanupProperties.class);
    }
}
