package com.my.movierecord.omdb.client;

import com.my.movierecord.common.client.ExternalApiErrorHandler;
import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.common.exception.ExternalApiTransientException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import java.net.SocketTimeoutException;
import org.hamcrest.Matcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

/**
 * OMDb 평점 호출의 resilience4j 설정을 실제 프록시로 검증한다.
 * 상세 화면이 OMDb 를 동기로 기다리므로 타임아웃은 재시도하지 않고, 5xx·429 만 한 번 더 시도한다.
 * 다른 외부 API 의 재시도 설정은 기본값 그대로여야 한다.
 */
@SpringBootTest(properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
class OmdbClientResilienceTest {

    private static final String OMDB_URL_PREFIX = "http://omdb.test?i=";
    private static final String IMDB_ID = "tt1375666";

    @TestConfiguration
    static class MockServerConfig {

        static final RestClient.Builder OMDB = RestClient.builder()
                .baseUrl("http://omdb.test")
                .defaultStatusHandler(HttpStatusCode::isError, ExternalApiErrorHandler.forApi("omdb"));
        static final MockRestServiceServer OMDB_SERVER = MockRestServiceServer.bindTo(OMDB).build();

        @Bean
        RestClient omdbRestClient() {
            return OMDB.build();
        }
    }

    @Autowired
    OmdbClient omdbClient;

    @Autowired
    CircuitBreakerRegistry circuitBreakerRegistry;

    @Autowired
    RetryRegistry retryRegistry;

    @BeforeEach
    void reset() {
        MockServerConfig.OMDB_SERVER.reset();
        circuitBreakerRegistry.circuitBreaker("omdbApi").reset();
    }

    private static Matcher<String> omdbRequest() {
        return startsWith(OMDB_URL_PREFIX);
    }

    @Test
    void 읽기_타임아웃은_재시도하지_않고_한번만_호출한_뒤_빈목록으로_degrade한다() {
        MockServerConfig.OMDB_SERVER.expect(ExpectedCount.once(), requestTo(omdbRequest()))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThat(omdbClient.getRatings(IMDB_ID)).isEmpty();

        MockServerConfig.OMDB_SERVER.verify();
        // 서킷에는 실패로 집계돼야 반복 장애 때 열린다.
        assertThat(circuitBreakerRegistry.circuitBreaker("omdbApi").getMetrics().getNumberOfFailedCalls())
                .isEqualTo(1);
    }

    @Test
    void 서버_5xx는_한번만_다시_시도해_최대_2회_호출한_뒤_빈목록으로_degrade한다() {
        MockServerConfig.OMDB_SERVER.expect(ExpectedCount.times(2), requestTo(omdbRequest()))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThat(omdbClient.getRatings(IMDB_ID)).isEmpty();

        MockServerConfig.OMDB_SERVER.verify();
    }

    @Test
    void omdbApi_재시도는_타임아웃을_빼고_일시장애만_대상으로_최대_2회다() {
        RetryConfig omdb = retryRegistry.retry("omdbApi").getRetryConfig();

        assertThat(omdb.getMaxAttempts()).isEqualTo(2);
        assertThat(omdb.getExceptionPredicate().test(new ResourceAccessException("timeout"))).isFalse();
        assertThat(omdb.getExceptionPredicate().test(
                new ExternalApiTransientException("omdb", 503, "unavailable"))).isTrue();
        // ignore-exceptions(4xx)는 기본값을 그대로 상속한다.
        assertThat(omdb.getExceptionPredicate().test(
                new ExternalApiClientException("omdb", 404, "not found"))).isFalse();
    }

    @Test
    void 다른_API의_재시도_설정은_기본값_그대로다() {
        for (String instance : new String[] {"tmdbApi", "kobisApi"}) {
            RetryConfig config = retryRegistry.retry(instance).getRetryConfig();
            assertThat(config.getMaxAttempts()).as(instance).isEqualTo(3);
            assertThat(config.getExceptionPredicate().test(new ResourceAccessException("timeout")))
                    .as(instance).isTrue();
        }
        for (String instance : new String[] {"lotteCinemaApi", "megaboxApi"}) {
            RetryConfig config = retryRegistry.retry(instance).getRetryConfig();
            assertThat(config.getMaxAttempts()).as(instance).isEqualTo(2);
            assertThat(config.getExceptionPredicate().test(new ResourceAccessException("timeout")))
                    .as(instance).isTrue();
        }
    }

    @Test
    void omdbApi_서킷은_기본_느린호출_기준을_쓰고_타임아웃을_실패로_집계한다() {
        // 1.5~2s 에 성공한 응답이 서킷을 열어 평점을 숨기지 않도록 느린 호출 기준은 재정의하지 않는다.
        // 응답하지 않는 OMDb 는 타임아웃(ResourceAccessException)이 실패로 집계돼 실패율로 서킷이 열린다.
        var omdb = circuitBreakerRegistry.circuitBreaker("omdbApi").getCircuitBreakerConfig();
        var tmdb = circuitBreakerRegistry.circuitBreaker("tmdbApi").getCircuitBreakerConfig();

        assertThat(omdb.getSlowCallDurationThreshold()).isEqualTo(tmdb.getSlowCallDurationThreshold());
        assertThat(omdb.getRecordExceptionPredicate().test(new ResourceAccessException("timeout"))).isTrue();
    }

    @Test
    void 서킷이_열려_있으면_OMDb를_부르지_않고_빈목록을_준다() {
        MockServerConfig.OMDB_SERVER.expect(ExpectedCount.never(), requestTo(omdbRequest()));
        circuitBreakerRegistry.circuitBreaker("omdbApi").transitionToOpenState();

        assertThat(omdbClient.getRatings(IMDB_ID)).isEmpty();

        MockServerConfig.OMDB_SERVER.verify();
    }
}
