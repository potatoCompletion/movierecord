package com.my.movierecord.booking.client;

import com.my.movierecord.common.client.ExternalApiErrorHandler;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 영화관 클라이언트의 resilience4j 설정을 실제 프록시로 검증한다.
 * 내부 엔드포인트라 4xx·응답 구조 오류도 서킷 실패로 집계하고, 재시도는 일시 장애에만 최대 2회 호출한다.
 * 몇 번 실패하면 서킷이 열려 외부 호출 없이 빈 목록을 돌려준다.
 */
@SpringBootTest(properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
class CinemaClientResilienceTest {

    private static final String MEGABOX_URL = "http://megabox.test/on/oh/oha/Movie/selectMovieList.do";
    private static final String LOTTE_URL = "http://lotte.test/LCWS/Movie/MovieData.aspx";

    @TestConfiguration
    static class MockServerConfig {

        static final RestClient.Builder MEGABOX = builder("http://megabox.test", "megabox");
        static final MockRestServiceServer MEGABOX_SERVER = MockRestServiceServer.bindTo(MEGABOX).build();
        static final RestClient.Builder LOTTE = builder("http://lotte.test", "lotteCinema");
        static final MockRestServiceServer LOTTE_SERVER = MockRestServiceServer.bindTo(LOTTE).build();

        private static RestClient.Builder builder(String baseUrl, String api) {
            return RestClient.builder()
                    .baseUrl(baseUrl)
                    .defaultStatusHandler(HttpStatusCode::isError, ExternalApiErrorHandler.forApi(api));
        }

        @Bean
        RestClient megaboxRestClient() {
            return MEGABOX.build();
        }

        @Bean
        RestClient lotteCinemaRestClient() {
            return LOTTE.build();
        }
    }

    @Autowired
    MegaboxClient megaboxClient;

    @Autowired
    LotteCinemaClient lotteCinemaClient;

    @Autowired
    CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeEach
    void reset() {
        MockServerConfig.MEGABOX_SERVER.reset();
        MockServerConfig.LOTTE_SERVER.reset();
        circuitBreakerRegistry.circuitBreaker("megaboxApi").reset();
        circuitBreakerRegistry.circuitBreaker("lotteCinemaApi").reset();
    }

    private long failedCalls(String instance) {
        return circuitBreakerRegistry.circuitBreaker(instance).getMetrics().getNumberOfFailedCalls();
    }

    @Test
    void 메가박스_응답_구조가_바뀌면_재시도없이_빈목록으로_degrade하고_서킷에_집계한다() {
        MockServerConfig.MEGABOX_SERVER.expect(ExpectedCount.once(), requestTo(MEGABOX_URL))
                .andRespond(withSuccess("{\"msg\":\"점검 중\"}", MediaType.APPLICATION_JSON));

        assertThat(megaboxClient.getBookableMovies()).isEmpty();

        MockServerConfig.MEGABOX_SERVER.verify();
        assertThat(failedCalls("megaboxApi")).isEqualTo(1);
    }

    @Test
    void 롯데_응답에_Movies_Items가_없으면_빈목록으로_degrade하고_서킷에_집계한다() {
        MockServerConfig.LOTTE_SERVER.expect(ExpectedCount.once(), requestTo(LOTTE_URL))
                .andRespond(withSuccess("{\"IsOK\":\"false\"}", MediaType.TEXT_HTML));

        assertThat(lotteCinemaClient.getBookableMovies()).isEmpty();

        MockServerConfig.LOTTE_SERVER.verify();
        assertThat(failedCalls("lotteCinemaApi")).isEqualTo(1);
    }

    @Test
    void 영화관_4xx는_재시도하지_않지만_서킷에는_실패로_집계한다() {
        MockServerConfig.MEGABOX_SERVER.expect(ExpectedCount.once(), requestTo(MEGABOX_URL))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThat(megaboxClient.getBookableMovies()).isEmpty();

        MockServerConfig.MEGABOX_SERVER.verify();
        assertThat(failedCalls("megaboxApi")).isEqualTo(1);
    }

    @Test
    void 영화관_5xx는_한번만_다시_시도한다() {
        MockServerConfig.MEGABOX_SERVER.expect(ExpectedCount.times(2), requestTo(MEGABOX_URL))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThat(megaboxClient.getBookableMovies()).isEmpty();

        MockServerConfig.MEGABOX_SERVER.verify();
        assertThat(failedCalls("megaboxApi")).isEqualTo(2);
    }

    @Test
    void 메가박스가_403을_반복하면_서킷이_열려_더는_호출하지_않고_빈목록을_준다() {
        AtomicInteger requests = new AtomicInteger();
        MockServerConfig.MEGABOX_SERVER.expect(ExpectedCount.manyTimes(), requestTo(MEGABOX_URL))
                .andRespond(request -> {
                    requests.incrementAndGet();
                    return withStatus(HttpStatus.FORBIDDEN).createResponse(request);
                });
        int minimumCalls = circuitBreakerRegistry.circuitBreaker("megaboxApi")
                .getCircuitBreakerConfig().getMinimumNumberOfCalls();

        for (int i = 0; i < minimumCalls; i++) {
            assertThat(megaboxClient.getBookableMovies()).isEmpty();
        }
        assertThat(circuitBreakerRegistry.circuitBreaker("megaboxApi").getState())
                .isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(requests).hasValue(minimumCalls);

        // 열린 동안에는 CallNotPermittedException 이 fallback 을 타서 외부 호출 없이 빈 목록이 된다.
        assertThat(megaboxClient.getBookableMovies()).isEmpty();
        assertThat(megaboxClient.getBookableMovies()).isEmpty();
        assertThat(requests).hasValue(minimumCalls);
    }

    @Test
    void 롯데가_파싱할_수_없는_본문을_반복하면_서킷이_열려_더는_호출하지_않는다() {
        AtomicInteger requests = new AtomicInteger();
        MockServerConfig.LOTTE_SERVER.expect(ExpectedCount.manyTimes(), requestTo(LOTTE_URL))
                .andRespond(request -> {
                    requests.incrementAndGet();
                    return withSuccess("<html>점검 중</html>", MediaType.TEXT_HTML).createResponse(request);
                });
        int minimumCalls = circuitBreakerRegistry.circuitBreaker("lotteCinemaApi")
                .getCircuitBreakerConfig().getMinimumNumberOfCalls();

        for (int i = 0; i < minimumCalls; i++) {
            assertThat(lotteCinemaClient.getBookableMovies()).isEmpty();
        }
        assertThat(circuitBreakerRegistry.circuitBreaker("lotteCinemaApi").getState())
                .isEqualTo(CircuitBreaker.State.OPEN);

        assertThat(lotteCinemaClient.getBookableMovies()).isEmpty();
        assertThat(requests).hasValue(minimumCalls);
    }
}
