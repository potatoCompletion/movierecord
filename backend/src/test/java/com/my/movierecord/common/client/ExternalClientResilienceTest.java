package com.my.movierecord.common.client;

import com.my.movierecord.booking.client.LotteCinemaClient;
import com.my.movierecord.booking.client.MegaboxClient;
import com.my.movierecord.omdb.client.OmdbClient;
import com.my.movierecord.tmdb.client.TmdbClient;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * TMDB/OMDB 클라이언트의 하이브리드 degradation 계약을 실제 컨텍스트에서 검증한다.
 * RestClient 빈을 항상 전송 오류(IOException → ResourceAccessException)를 내는 스텁으로
 * 오버라이드해, resilience4j 를 거친 최종 동작을 확인한다(TMDB 부가 호출은 재시도 소진 후, OMDb 는 전송 오류를
 * 재시도하지 않고 바로 fallback).
 *
 * <ul>
 *   <li>부가 호출(홈 캐러셀, OMDB 평점)은 fallback 으로 빈 결과를 반환한다.</li>
 *   <li>핵심 호출(영화 상세)은 fallback 없이 예외를 전파한다.</li>
 * </ul>
 */
@SpringBootTest(properties = "spring.main.allow-bean-definition-overriding=true")
@ActiveProfiles("test")
class ExternalClientResilienceTest {

    @TestConfiguration
    static class StubClientConfig {

        @Bean
        RestClient tmdbRestClient() {
            return alwaysFailingClient("tmdb");
        }

        @Bean
        RestClient omdbRestClient() {
            return alwaysFailingClient("omdb");
        }

        @Bean
        RestClient lotteCinemaRestClient() {
            return alwaysFailingClient("lotteCinema");
        }

        @Bean
        RestClient megaboxRestClient() {
            return alwaysFailingClient("megabox");
        }

        private RestClient alwaysFailingClient(String api) {
            ClientHttpRequestFactory failingFactory = (uri, httpMethod) -> {
                throw new IOException("simulated " + api + " transport failure");
            };
            return RestClient.builder()
                    .baseUrl("http://localhost")
                    .requestFactory(failingFactory)
                    .defaultStatusHandler(HttpStatusCode::isError, ExternalApiErrorHandler.forApi(api))
                    .build();
        }
    }

    @Autowired
    TmdbClient tmdbClient;

    @Autowired
    OmdbClient omdbClient;

    @Autowired
    LotteCinemaClient lotteCinemaClient;

    @Autowired
    MegaboxClient megaboxClient;

    @Autowired
    CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeEach
    void resetCircuitBreakers() {
        circuitBreakerRegistry.circuitBreaker("tmdbApi").reset();
        circuitBreakerRegistry.circuitBreaker("omdbApi").reset();
        circuitBreakerRegistry.circuitBreaker("lotteCinemaApi").reset();
        circuitBreakerRegistry.circuitBreaker("megaboxApi").reset();
    }

    @Test
    void 부가_TMDB_호출은_실패시_빈결과로_degrade() {
        assertThat(tmdbClient.getNowPlaying()).isEmpty();
        assertThat(tmdbClient.getUpcoming()).isEmpty();
        // 작품별 한국 개봉일 조회 실패는 null 로 degrade 되어 호출측이 discover 날짜로 폴백한다.
        assertThat(tmdbClient.getKoreanReleaseDate(1L, LocalDate.now())).isNull();
    }

    /** 헤더 자동완성(/api/tmdb/search/unified)과 기록 폼 제목 검색은 부가 영역, 검색 결과 화면은 핵심 콘텐츠다. */
    @Test
    void TMDB_검색은_자동완성_제목검색만_빈결과로_degrade하고_검색결과는_예외를_전파() {
        assertThat(tmdbClient.searchMultiSuggest("인셉션")).isEmpty();
        assertThat(tmdbClient.searchMulti("인셉션")).isEmpty();
        assertThatThrownBy(() -> tmdbClient.searchMultiUnified("인셉션"))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void 핵심_TMDB_상세호출은_실패시_예외를_전파() {
        assertThatThrownBy(() -> tmdbClient.getMovieDetail(1L))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void OMDB_평점_호출은_실패시_빈결과로_degrade() {
        assertThat(omdbClient.getRatings("tt1375666")).isEmpty();
    }

    @Test
    void 영화관_예매목록_호출은_실패시_빈결과로_degrade() {
        // 상세 페이지는 빈 목록을 받으면 영화관 예매 메인 링크로 대신한다.
        assertThat(lotteCinemaClient.getBookableMovies()).isEmpty();
        assertThat(megaboxClient.getBookableMovies()).isEmpty();
    }
}
