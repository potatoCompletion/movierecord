package com.my.movierecord.auth.api;

import com.my.movierecord.auth.domain.RefreshToken;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.RefreshTokenRepository;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.service.RefreshTokenCacheService;
import com.my.movierecord.config.OAuth2RedirectProperties;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 전체 컨텍스트(실제 {@code AuthenticationManager}, {@code TokenService}, DB)로 인증 API와 서버 렌더링 화면이 함께
 * 동작하는지 검증한다. Redis 캐시만 목으로 바꾼다(DB 원장이 기준이므로 동작은 같다).
 *
 * <p>CSRF 토큰은 실제 경로로 얻는다: API 는 {@code XSRF-TOKEN} 쿠키 값을 헤더로, 서버 렌더링 폼은 Thymeleaf 가 그린
 * {@code _csrf} 숨은 필드 값을 파라미터로 보낸다({@code csrf.spa()}가 둘 다 받아야 한다). 로그인·회원가입 화면은 SPA 로
 * 옮겼으므로, 숨은 필드는 로그인한 사용자의 마이페이지(헤더 로그아웃 폼)에서 얻는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
// XSRF-TOKEN 쿠키 발급을 단언하므로, csrf() 후처리기가 저장소를 바꿔 둔 컨텍스트를 이어 받지 않게 새로 시작한다(docs/testing.md).
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class AuthApiIntegrationTest {

    private static final String PASSWORD = "correct-pass1";
    private static final String WRONG_PASSWORD = "wrong-pass1";
    private static final String OAUTH_SENTINEL = "OAUTH_ACCOUNT_NO_PASSWORD";
    private static final String XSRF_COOKIE = "XSRF-TOKEN";
    private static final Pattern HIDDEN_CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");

    @Autowired
    MockMvc mockMvc;

    @Autowired
    UserRepository userRepository;

    @Autowired
    RefreshTokenRepository refreshTokenRepository;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    OAuth2RedirectProperties oauth2Redirects;

    @MockitoBean
    RefreshTokenCacheService refreshTokenCacheService;

    private final List<Long> createdUserIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        save(formUser("ai_active", UserStatus.ACTIVE));
        save(formUser("ai_pending", UserStatus.PENDING));
        save(formUser("ai_withdrawn", UserStatus.WITHDRAWN));
        save(User.builder()
                .username("ai_oauth")
                .password("{noop}" + OAUTH_SENTINEL)
                .name("소셜사용자")
                .status(UserStatus.ACTIVE)
                .role("ROLE_USER")
                .provider("NAVER")
                .providerId("ai-n001")
                .build());
    }

    @AfterEach
    void tearDown() {
        refreshTokenRepository.deleteAll(refreshTokenRepository.findAll().stream()
                .filter(token -> createdUserIds.contains(token.getUserId()))
                .toList());
        userRepository.deleteAllById(createdUserIds);
    }

    // ===== JSON 로그인: 상태 안내는 비밀번호가 맞을 때만 =====

    @ParameterizedTest(name = "{0} / {1} → {2} {3}")
    @CsvSource({
            // 계정        , 비밀번호                 , 상태, code
            "ai_unknown    , " + PASSWORD + "         , 401 , INVALID_CREDENTIALS",
            "ai_unknown    , " + WRONG_PASSWORD + "   , 401 , INVALID_CREDENTIALS",
            "ai_active     , " + WRONG_PASSWORD + "   , 401 , INVALID_CREDENTIALS",
            "ai_pending    , " + PASSWORD + "         , 403 , ACCOUNT_PENDING",
            "ai_pending    , " + WRONG_PASSWORD + "   , 401 , INVALID_CREDENTIALS",
            "ai_withdrawn  , " + PASSWORD + "         , 403 , ACCOUNT_WITHDRAWN",
            "ai_withdrawn  , " + WRONG_PASSWORD + "   , 401 , INVALID_CREDENTIALS",
            "ai_oauth      , " + OAUTH_SENTINEL + "   , 401 , INVALID_CREDENTIALS",
            "ai_oauth      , " + WRONG_PASSWORD + "   , 401 , INVALID_CREDENTIALS",
    })
    void JSON_로그인은_비밀번호_검증_이후에만_계정_상태를_드러낸다(String username, String password, int status,
                                                     String code) throws Exception {
        Cookie xsrf = fetchXsrfCookie();
        MvcResult result = mockMvc.perform(apiPost("/api/auth/login", xsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(username, password)))
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code))
                .andReturn();

        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .noneMatch(c -> c.startsWith(CookieUtil.ACCESS_TOKEN + "=") || c.startsWith(CookieUtil.REFRESH_TOKEN + "="));
    }

    /** 로그인 → 현재 사용자 → 토큰 회전 → 로그아웃 → 로그아웃한 토큰으로 회전 실패. */
    @Test
    void 로그인부터_로그아웃까지_실제_토큰으로_이어진다() throws Exception {
        Cookie xsrf = fetchXsrfCookie();

        MvcResult login = mockMvc.perform(apiPost("/api/auth/login", xsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("ai_active", PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("ai_active"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andReturn();
        Cookie access = login.getResponse().getCookie(CookieUtil.ACCESS_TOKEN);
        Cookie refresh = login.getResponse().getCookie(CookieUtil.REFRESH_TOKEN);
        assertThat(refresh).isNotNull();
        assertThat(refresh.getPath()).isEqualTo("/api/auth");

        mockMvc.perform(get("/api/me").cookie(access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("ai_active"));

        MvcResult rotated = mockMvc.perform(apiPost("/api/auth/refresh", xsrf).cookie(refresh))
                .andExpect(status().isNoContent())
                .andReturn();
        Cookie newRefresh = rotated.getResponse().getCookie(CookieUtil.REFRESH_TOKEN);
        assertThat(newRefresh.getValue()).isNotEqualTo(refresh.getValue());

        mockMvc.perform(apiPost("/api/auth/logout", xsrf).cookie(newRefresh))
                .andExpect(status().isNoContent());

        mockMvc.perform(apiPost("/api/auth/refresh", xsrf).cookie(newRefresh))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("REFRESH_INVALID"));
    }

    // ===== 서버 렌더링 화면 회귀: 폼의 _csrf 숨은 필드가 csrf.spa() 에서도 통과한다 =====

    /** 헤더의 로그아웃(logout.js)은 폼의 _csrf 값을 urlencoded 본문으로 POST /api/auth/logout 에 보낸다. */
    @Test
    void 화면의_숨은_csrf_필드로_API_로그아웃이_리프레시_토큰을_폐기한다() throws Exception {
        LoginCookies login = loginCookies();
        PageToken page = pageToken("/my-page", login.access());
        Cookie refresh = login.refresh();

        mockMvc.perform(post("/api/auth/logout")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .cookie(page.xsrfCookie(), refresh)
                        .param("_csrf", page.hiddenToken()))
                .andExpect(status().isNoContent());

        assertThat(refreshTokenRepository.findAll())
                .filteredOn(token -> createdUserIds.contains(token.getUserId()))
                .isNotEmpty()
                .allMatch(RefreshToken::isRevoked);
    }

    /**
     * 로그아웃 대체 경로(POST /auth/logout)에는 리프레시 쿠키(Path=/api/auth)가 실리지 않는다. 액세스 토큰 쿠키(Path=/)로
     * 그 로그인을 찾아 서버의 리프레시 토큰도 폐기해야 한다.
     */
    @Test
    void 로그아웃_대체_경로도_리프레시_쿠키_없이_그_로그인의_리프레시_토큰을_폐기한다() throws Exception {
        LoginCookies login = loginCookies();
        PageToken page = pageToken("/my-page", login.access());

        mockMvc.perform(post("/auth/logout")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .cookie(page.xsrfCookie(), login.access())
                        .param("_csrf", page.hiddenToken()))
                .andExpect(status().is3xxRedirection());

        Cookie xsrf = fetchXsrfCookie();
        mockMvc.perform(apiPost("/api/auth/refresh", xsrf).cookie(login.refresh()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("REFRESH_INVALID"));
    }

    // ===== 오류 응답: /api/** 는 Problem JSON, 서버 렌더링 경로는 기존 처리 =====

    /** CsrfFilter 가 SecurityConfig 의 접근 거부 핸들러(ApiAccessDeniedHandler)를 쓰는지 전체 컨텍스트에서 고정한다. */
    @Test
    void API_CSRF_실패는_커스텀_핸들러의_403_Problem이다() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("ai_active", PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    @Test
    void 서버_렌더링_경로의_CSRF_실패는_기존처럼_403이고_Problem이_아니다() throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/logout"))
                .andExpect(status().isForbidden())
                .andReturn();

        assertThat(result.getResponse().getContentType()).isNotEqualTo(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    }

    @Test
    void API_미인증은_401_Problem이고_서버_렌더링_경로는_원래_경로를_next로_SPA_로그인_화면에_넘긴다() throws Exception {
        mockMvc.perform(get("/api/me").accept(MediaType.TEXT_HTML))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(get("/my-page").accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login?next=%2Fmy-page"));

        mockMvc.perform(get("/records/new").queryParam("tmdbId", "1").accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login?next=%2Frecords%2Fnew%3FtmdbId%3D1"));
    }

    /** 서버 렌더링 화면 헤더의 로그인 링크도 지금 화면을 next 로 넘긴다(LoginLinkAdvice). */
    @Test
    void 서버_렌더링_헤더의_로그인_링크는_지금_화면을_next로_넘긴다() throws Exception {
        String html = mockMvc.perform(get("/records").queryParam("sort", "latest").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("href=\"/auth/login?next=%2Frecords%3Fsort%3Dlatest\"");
    }

    /** 로그인·회원가입 화면은 SPA 라 운영에서는 nginx 가 서빙한다. Spring 까지 와도 리다이렉트 루프 없이 404 다. */
    @Test
    void 로그인_회원가입_화면은_Spring이_그리지_않는다() throws Exception {
        mockMvc.perform(get("/auth/login").accept(MediaType.TEXT_HTML)).andExpect(status().isNotFound());
        mockMvc.perform(get("/auth/signup").accept(MediaType.TEXT_HTML)).andExpect(status().isNotFound());
    }

    // ===== CSRF 회귀: 토큰을 엉뚱한 곳·형태로 보내면 모두 403 =====

    @Test
    void 회원가입_API는_CSRF_토큰이_없으면_403() throws Exception {
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupJson("ai_csrf_none")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        assertThat(userRepository.findByUsername("ai_csrf_none")).isEmpty();
    }

    /** {@code _csrf} 파라미터는 XOR 마스킹 값만 받는다. 쿠키 원문을 넣으면 거절한다. */
    @Test
    void 화면_폼의_csrf_파라미터에_원문_토큰을_넣으면_403() throws Exception {
        LoginCookies login = loginCookies();
        PageToken page = pageToken("/my-page", login.access());

        mockMvc.perform(post("/api/auth/logout")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .cookie(page.xsrfCookie(), login.refresh())
                        .param("_csrf", page.xsrfCookie().getValue()))
                .andExpect(status().isForbidden());
        assertThat(refreshTokenRepository.findAll())
                .filteredOn(token -> createdUserIds.contains(token.getUserId()))
                .noneMatch(RefreshToken::isRevoked);
    }

    /** {@code X-XSRF-TOKEN} 헤더는 쿠키 원문만 받는다. 화면의 마스킹 값을 넣으면 거절한다. */
    @Test
    void 회원가입_API_헤더에_마스킹_토큰을_넣으면_403() throws Exception {
        PageToken page = pageToken("/my-page", loginCookies().access());

        mockMvc.perform(post("/api/auth/signup")
                        .cookie(page.xsrfCookie())
                        .header("X-XSRF-TOKEN", page.hiddenToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupJson("ai_csrf_masked")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        assertThat(userRepository.findByUsername("ai_csrf_masked")).isEmpty();
    }

    /** 끝에 / 가 붙은 경로는 로그인 엔드포인트가 아니다. 공개 규칙을 우회하지 못하고 미인증 401 이다. */
    @Test
    void 끝에_슬래시가_붙은_로그인_경로는_401() throws Exception {
        Cookie xsrf = fetchXsrfCookie();

        mockMvc.perform(apiPost("/api/auth/login/", xsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("ai_active", PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    // ===== 회원가입: 500 이 되던 입력 =====

    /** 한글 25자(75바이트) 비밀번호는 BCrypt 상한을 넘는다. 필드 오류(400)여야 한다(500 아님). */
    @Test
    void 회원가입_API는_72바이트를_넘는_비밀번호를_필드_오류로_돌려준다() throws Exception {
        Cookie xsrf = fetchXsrfCookie();
        String password = "가".repeat(25);

        mockMvc.perform(apiPost("/api/auth/signup", xsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"가입자\",\"username\":\"ai_long_pw\",\"password\":\"%s\",\"passwordConfirm\":\"%s\"}"
                                .formatted(password, password)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'password')].code").value("Utf8MaxBytes"));
        assertThat(userRepository.findByUsername("ai_long_pw")).isEmpty();
    }

    /** 다른 사용자가 닉네임으로 쓰는 값을 아이디로 가입해도 가입된다(기본 닉네임에 숫자 접미사). */
    @Test
    void 아이디가_다른_사용자의_닉네임과_같아도_가입된다() throws Exception {
        User owner = userRepository.findByUsername("ai_active").orElseThrow();
        owner.updateNickname("ai_nick_taken");
        userRepository.save(owner);
        Cookie xsrf = fetchXsrfCookie();

        mockMvc.perform(apiPost("/api/auth/signup", xsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupJson("ai_nick_taken")))
                .andExpect(status().isCreated());

        User created = userRepository.findByUsername("ai_nick_taken").orElseThrow();
        createdUserIds.add(created.getId());
        assertThat(created.getNickname()).matches("ai_nick_taken_\\d{4}");
    }

    /**
     * OAuth2 실패는 SPA 로그인 화면이 읽는 안내 쿼리(?disabled, ?withdrawn, 취소·실패는 ?oauthError)로, 성공은 서버 렌더링 화면으로
     * 보낸다. 쿼리 값은 설정에만 있고 요청에서 받지 않는다.
     */
    @Test
    void OAuth2_리다이렉트_기본값은_SPA_로그인_화면의_안내_쿼리다() {
        assertThat(oauth2Redirects).isEqualTo(new OAuth2RedirectProperties(
                "/records", "/auth/login?disabled", "/auth/login?withdrawn", "/auth/login?oauthError",
                "/auth/login?oauthError"));
    }

    // ===== 도우미 =====

    private LoginCookies loginCookies() throws Exception {
        Cookie xsrf = fetchXsrfCookie();
        MvcResult result = mockMvc.perform(apiPost("/api/auth/login", xsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("ai_active", PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        return new LoginCookies(result.getResponse().getCookie(CookieUtil.ACCESS_TOKEN),
                result.getResponse().getCookie(CookieUtil.REFRESH_TOKEN));
    }

    private Cookie fetchXsrfCookie() throws Exception {
        Cookie xsrf = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(XSRF_COOKIE);
        assertThat(xsrf).isNotNull();
        assertThat(xsrf.isHttpOnly()).isFalse();
        return xsrf;
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder apiPost(
            String path, Cookie xsrf) {
        return post(path).cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue());
    }

    /** 페이지를 받아 Thymeleaf 가 그린 _csrf 숨은 필드 값과, 같은 응답이 설정한 XSRF-TOKEN 쿠키를 꺼낸다. */
    private PageToken pageToken(String path, Cookie access) throws Exception {
        MvcResult page = mockMvc.perform(get(path).cookie(access)).andExpect(status().isOk()).andReturn();
        Matcher matcher = HIDDEN_CSRF.matcher(page.getResponse().getContentAsString());
        assertThat(matcher.find()).as("%s 에 _csrf 숨은 필드가 있어야 한다", path).isTrue();
        Cookie xsrf = page.getResponse().getCookie(XSRF_COOKIE);
        assertThat(xsrf).isNotNull();
        // 숨은 필드는 XOR 마스킹 값이라 쿠키 원문과 다르다(BREACH 보호).
        assertThat(matcher.group(1)).isNotEqualTo(xsrf.getValue());
        return new PageToken(xsrf, matcher.group(1));
    }

    private static String signupJson(String username) {
        return "{\"name\":\"가입자\",\"username\":\"%s\",\"password\":\"pass12345\",\"passwordConfirm\":\"pass12345\"}"
                .formatted(username);
    }

    private static String loginJson(String username, String password) {
        return "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password);
    }

    private User formUser(String username, UserStatus status) {
        return User.builder()
                .username(username)
                .password(passwordEncoder.encode(PASSWORD))
                .name("테스터")
                .status(status)
                .role("ROLE_USER")
                .build();
    }

    private void save(User user) {
        createdUserIds.add(userRepository.save(user).getId());
    }

    private record LoginCookies(Cookie access, Cookie refresh) {
    }

    private record PageToken(Cookie xsrfCookie, String hiddenToken) {
    }
}
