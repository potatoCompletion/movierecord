package com.my.movierecord.person.api;

import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.common.exception.ExternalApiTransientException;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.support.SecurityTestConfig;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbPersonDetail;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.Duration;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /api/people/{personId}} 계약 테스트. 실제 {@code SecurityConfig}로 비로그인 요청을 보내고,
 * 응답(상태 코드, 헤더, 본문)이 {@code api/openapi.yaml}과 맞는지 openapi-request-validator로 검증한다.
 * 스키마로 표현되지 않는 값(오류 {@code code}, 매핑 결과)은 jsonPath로 따로 확인한다.
 */
@WebMvcTest(PersonApiController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class})
@ActiveProfiles("test")
class PersonApiContractTest {

    /** Gradle test 태스크가 넘기는 스펙 경로. IDE에서 backend/ 를 작업 디렉터리로 돌릴 때를 위한 기본값을 둔다. */
    private static final String SPEC = Path.of(System.getProperty("openapi.spec", "../api/openapi.yaml"))
            .toAbsolutePath().normalize().toString();

    @Autowired
    MockMvc mockMvc;

    /** 운영 설정(10s)과 구분되는 값으로 두어, Retry-After 가 레지스트리 설정에서 왔는지 확인한다. */
    private static final Duration TMDB_OPEN_STATE_WAIT = Duration.ofSeconds(30);

    @TestConfiguration
    static class CircuitBreakerTestConfig {
        @Bean
        CircuitBreakerRegistry circuitBreakerRegistry() {
            CircuitBreakerRegistry registry = CircuitBreakerRegistry.ofDefaults();
            registry.circuitBreaker("tmdbApi",
                    CircuitBreakerConfig.custom().waitDurationInOpenState(TMDB_OPEN_STATE_WAIT).build());
            return registry;
        }
    }

    @Autowired
    CircuitBreakerRegistry circuitBreakerRegistry;

    @MockitoBean
    TmdbClient tmdbClient;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    @Test
    void 인물_상세_200_스펙과_일치() throws Exception {
        given(tmdbClient.getPersonDetail(287L)).willReturn(new TmdbPersonDetail(
                287L, "브래드 피트", "/p.jpg", "https://image.tmdb.org/t/p/w342/p.jpg",
                "소개", "1963-12-18", "Acting",
                List.of(
                        new TmdbPersonDetail.FilmographyItem(550L, "movie", "파이트 클럽", "1999",
                                "/f.jpg", "https://image.tmdb.org/t/p/w185/f.jpg"),
                        new TmdbPersonDetail.FilmographyItem(1399L, "tv", "왕좌의 게임", null, null, null))));

        mockMvc.perform(get("/api/people/287").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.id").value(287))
                .andExpect(jsonPath("$.profileUrl").value("https://image.tmdb.org/t/p/w342/p.jpg"))
                .andExpect(jsonPath("$.profilePath").doesNotExist())
                .andExpect(jsonPath("$.filmography", hasSize(2)))
                .andExpect(jsonPath("$.filmography[0].mediaType").value("movie"))
                .andExpect(jsonPath("$.filmography[1].mediaType").value("tv"))
                .andExpect(jsonPath("$.filmography[1].year").value(nullValue()))
                .andExpect(jsonPath("$.filmography[1].posterPath").doesNotExist());
    }

    @Test
    void 인물_없음_404_CONTENT_NOT_FOUND() throws Exception {
        given(tmdbClient.getPersonDetail(anyLong())).willReturn(null);

        mockMvc.perform(get("/api/people/1"))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.instance").value("/api/people/1"));
    }

    @Test
    void TMDB_4xx_404_CONTENT_NOT_FOUND() throws Exception {
        given(tmdbClient.getPersonDetail(anyLong()))
                .willThrow(new ExternalApiClientException("tmdb", 404, "not found"));

        mockMvc.perform(get("/api/people/1"))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
    }

    @Test
    void 외부_API_장애_503_EXTERNAL_UNAVAILABLE() throws Exception {
        given(tmdbClient.getPersonDetail(anyLong()))
                .willThrow(new ExternalApiTransientException("tmdb", 500, "boom"));

        mockMvc.perform(get("/api/people/1"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                // 재시도를 소진한 일반 장애는 회복 시점을 모르므로 Retry-After 를 보내지 않는다.
                .andExpect(header().doesNotExist("Retry-After"))
                .andExpect(jsonPath("$.code").value("EXTERNAL_UNAVAILABLE"))
                // 내부 예외 메시지는 본문에 싣지 않는다.
                .andExpect(jsonPath("$.detail").value(not(containsString("boom"))));
    }

    @Test
    void 서킷_오픈_503_Retry_After는_서킷_대기시간() throws Exception {
        given(tmdbClient.getPersonDetail(anyLong())).willThrow(CallNotPermittedException
                .createCallNotPermittedException(circuitBreakerRegistry.circuitBreaker("tmdbApi")));

        mockMvc.perform(get("/api/people/1"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Retry-After", String.valueOf(TMDB_OPEN_STATE_WAIT.toSeconds())))
                .andExpect(jsonPath("$.code").value("EXTERNAL_UNAVAILABLE"));
    }

    @Test
    void 예상하지_못한_예외_500_INTERNAL_ERROR() throws Exception {
        given(tmdbClient.getPersonDetail(anyLong()))
                .willThrow(new IllegalStateException("internal-secret-detail"));

        mockMvc.perform(get("/api/people/1"))
                .andExpect(status().isInternalServerError())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("internal-secret-detail"))))
                .andExpect(content().string(not(containsString("IllegalStateException"))));
    }

    @Test
    void 숫자가_아닌_ID_400_INVALID_PARAMETER() throws Exception {
        mockMvc.perform(get("/api/people/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        verifyNoInteractions(tmdbClient);
    }

    @Test
    void 최솟값_미만_ID_400_INVALID_PARAMETER() throws Exception {
        mockMvc.perform(get("/api/people/0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        verifyNoInteractions(tmdbClient);
    }
}
