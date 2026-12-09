package com.my.movierecord.omdb.config;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 실제 {@link OmdbConfig} 클라이언트를 연결은 받고 응답하지 않는 로컬 소켓에 붙여, 응답 대기가 읽기 타임아웃(2s)에서
 * 끊기는지 확인한다. 외부로 나가지 않는다. 예전 값(5s)이면 실패하고, 느린 CI 에서도 흔들리지 않게 여유를 둔다.
 */
class OmdbConfigTimeoutTest {

    private static final Duration UPPER_BOUND = Duration.ofMillis(2_500);

    @Test
    void 응답하지_않는_서버는_읽기_타임아웃_2초에서_끊긴다() throws Exception {
        // accept() 를 부르지 않아도 커널이 대기열에서 연결을 맺어 주므로, 연결은 되고 응답은 오지 않는다.
        try (ServerSocket silent = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            String baseUrl = "http://127.0.0.1:" + silent.getLocalPort();
            RestClient client = new OmdbConfig().omdbRestClient(new OmdbProperties(baseUrl, "dummy-key"));

            long start = System.nanoTime();
            assertThatThrownBy(() -> client.get().uri("/?i=tt1375666").retrieve().body(String.class))
                    .isInstanceOf(ResourceAccessException.class);
            Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

            assertThat(elapsed).isLessThan(UPPER_BOUND);
            // 즉시 실패(연결 거부 등)가 아니라 읽기 대기 끝에 끊겼는지 함께 본다.
            assertThat(elapsed).isGreaterThan(Duration.ofMillis(1_500));
        }
    }
}
