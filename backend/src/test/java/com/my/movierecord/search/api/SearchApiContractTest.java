package com.my.movierecord.search.api;

import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.security.JwtProvider;
import jakarta.servlet.http.Cookie;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.common.exception.ExternalApiTransientException;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.search.service.SearchService;
import com.my.movierecord.support.SecurityTestConfig;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbSearchItem;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /api/search}, {@code GET /api/search/titles} 계약 테스트. 실제 {@code SecurityConfig}로 요청을 보내고
 * 응답이 {@code api/openapi.yaml}과 맞는지 검증한다.
 */
@WebMvcTest(SearchApiController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class, SearchService.class})
@ActiveProfiles("test")
class SearchApiContractTest {

    private static final String SPEC = Path.of(System.getProperty("openapi.spec", "../api/openapi.yaml"))
            .toAbsolutePath().normalize().toString();

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JwtProvider jwtProvider;

    @MockitoBean
    TmdbClient tmdbClient;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    private static List<TmdbSearchItem> unifiedResults() {
        return List.of(
                new TmdbSearchItem(27205L, "인셉션", "/i.jpg", "https://image.tmdb.org/t/p/w185/i.jpg", "movie",
                        "2010-07-15"),
                new TmdbSearchItem(1399L, "왕좌의 게임", null, null, "tv", ""),
                new TmdbSearchItem(6193L, "레오나르도 디카프리오", "/l.jpg", "https://image.tmdb.org/t/p/w185/l.jpg",
                        "person", null),
                // 링크를 만들 수 없는 항목(ID 없음, 모르는 종류)은 뺀다.
                new TmdbSearchItem(null, "ID 없음", null, null, "movie", null),
                new TmdbSearchItem(7L, "모르는 종류", null, null, "collection", null));
    }

    @Test
    void 통합_검색_200_스펙과_일치() throws Exception {
        given(tmdbClient.searchMultiUnified("인셉션")).willReturn(unifiedResults());

        mockMvc.perform(get("/api/search").param("q", "  인셉션 ").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].id").value(27205))
                .andExpect(jsonPath("$[0].mediaType").value("movie"))
                .andExpect(jsonPath("$[0].releaseDate").value("2010-07-15"))
                .andExpect(jsonPath("$[0].posterUrl").value("https://image.tmdb.org/t/p/w185/i.jpg"))
                .andExpect(jsonPath("$[0].posterPath").doesNotExist())
                // TMDB 가 준 빈 날짜는 null 로 맞춘다.
                .andExpect(jsonPath("$[1].releaseDate").value(nullValue()))
                .andExpect(jsonPath("$[2].mediaType").value("person"))
                .andExpect(jsonPath("$[2].title").value("레오나르도 디카프리오"));

        // 앞뒤 공백을 지운 검색어로 부른다.
        verify(tmdbClient).searchMultiUnified("인셉션");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void 통합_검색_빈_검색어는_TMDB_를_부르지_않고_빈_목록(String q) throws Exception {
        // 검증기는 빈 값을 "필수 파라미터 없음"으로 보므로 openApi() 검증은 쓰지 않는다. 응답은 빈 배열이다.
        mockMvc.perform(get("/api/search").param("q", q))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(0)));

        verifyNoInteractions(tmdbClient);
    }

    @Test
    void 통합_검색_q_없음_400_INVALID_PARAMETER() throws Exception {
        // 요청 자체가 스펙에 어긋나므로 openApi() 검증은 쓰지 않고 응답 형식만 본다.
        mockMvc.perform(get("/api/search"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        verifyNoInteractions(tmdbClient);
    }

    @Test
    void 통합_검색_100자_초과_400_INVALID_PARAMETER() throws Exception {
        mockMvc.perform(get("/api/search").param("q", "가".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        verifyNoInteractions(tmdbClient);
    }

    @Test
    void 통합_검색_100자는_검색한다() throws Exception {
        given(tmdbClient.searchMultiUnified(anyString())).willReturn(List.of());

        mockMvc.perform(get("/api/search").param("q", "가".repeat(100)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    /** 검색 결과 화면은 핵심 콘텐츠라 TMDB 장애를 빈 결과로 숨기지 않는다. */
    @Test
    void 통합_검색_TMDB_장애_503_EXTERNAL_UNAVAILABLE() throws Exception {
        given(tmdbClient.searchMultiUnified(anyString()))
                .willThrow(new ExternalApiTransientException("tmdb", 500, "boom"));

        mockMvc.perform(get("/api/search").param("q", "인셉션"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("EXTERNAL_UNAVAILABLE"))
                .andExpect(content().string(not(containsString("boom"))));
    }

    @Test
    void 통합_검색_TMDB_인증_오류_502_EXTERNAL_ERROR() throws Exception {
        given(tmdbClient.searchMultiUnified(anyString()))
                .willThrow(new ExternalApiClientException("tmdb", 401, "unauthorized"));

        mockMvc.perform(get("/api/search").param("q", "인셉션"))
                .andExpect(status().isBadGateway())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(header().doesNotExist("Retry-After"))
                .andExpect(jsonPath("$.code").value("EXTERNAL_ERROR"));
    }

    @Test
    void 통합_검색_예상하지_못한_예외_500_INTERNAL_ERROR() throws Exception {
        given(tmdbClient.searchMultiUnified(anyString())).willThrow(new IllegalStateException("internal-secret"));

        mockMvc.perform(get("/api/search").param("q", "인셉션"))
                .andExpect(status().isInternalServerError())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("internal-secret"))));
    }

    @Test
    void 제목_검색_비로그인_401_UNAUTHENTICATED() throws Exception {
        // 인증 쿠키가 없는 요청은 스펙의 security 에 어긋나므로 openApi() 검증은 쓰지 않고 응답 형식만 본다.
        mockMvc.perform(get("/api/search/titles").param("q", "인셉션"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        verifyNoInteractions(tmdbClient);
    }

    @Test
    void 제목_검색_200_영화와_TV_만_posterPath_포함() throws Exception {
        given(tmdbClient.searchMulti("인셉션")).willReturn(List.of(
                new TmdbSearchItem(27205L, "인셉션", "/i.jpg", "https://image.tmdb.org/t/p/w185/i.jpg", "movie",
                        "2010-07-15"),
                new TmdbSearchItem(1399L, "왕좌의 게임", null, null, "tv", "2011-04-17"),
                new TmdbSearchItem(6193L, "인물", null, null, "person", null)));

        mockMvc.perform(get("/api/search/titles").param("q", "인셉션").cookie(accessToken()))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].posterPath").value("/i.jpg"))
                .andExpect(jsonPath("$[0].mediaType").value("movie"))
                .andExpect(jsonPath("$[1].mediaType").value("tv"))
                .andExpect(jsonPath("$[1].posterPath").value(nullValue()));
    }

    /** 제목 검색은 부가 기능이라 TMDB 장애 때 클라이언트(TmdbClient#searchMulti 의 fallback)가 빈 목록을 준다. */
    @Test
    void 제목_검색_TMDB_장애면_200_빈_목록() throws Exception {
        given(tmdbClient.searchMulti(anyString())).willReturn(List.of());

        mockMvc.perform(get("/api/search/titles").param("q", "인셉션").cookie(accessToken()))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void 제목_검색_q_없음_400_INVALID_PARAMETER() throws Exception {
        mockMvc.perform(get("/api/search/titles").cookie(accessToken()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    /** 실제 로그인과 같은 액세스 토큰 쿠키. 스펙의 security(accessTokenCookie)도 이 쿠키로 만족한다. */
    private Cookie accessToken() {
        return new Cookie(CookieUtil.ACCESS_TOKEN, jwtProvider.createAccessToken("demo", 1L, "ROLE_USER", "데모", null));
    }
}
