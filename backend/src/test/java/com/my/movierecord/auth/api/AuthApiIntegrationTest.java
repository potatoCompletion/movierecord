package com.my.movierecord.auth.api;

import com.my.movierecord.auth.domain.RefreshToken;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.RefreshTokenRepository;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.config.OAuth2RedirectProperties;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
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
 * 전체 컨텍스트(실제 {@code AuthenticationManager}, {@code TokenService}, DB)로 인증 API 와 로그아웃 대체 경로가
 * 동작하는지 검증한다.
 *
 * <p>CSRF 토큰은 실제 경로로 얻는다: {@code GET /api/auth/csrf}가 준 {@code XSRF-TOKEN} 쿠키 값을 헤더로 보낸다(SPA 와 같다).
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


    private final List<Long> createdUserIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        save(formUser("ai_active", UserStatus.ACTIVE));
        save(formUser("ai_pending", UserStatus.PENDING));
        save(formUser("ai_suspended", UserStatus.SUSPENDED));
        save(User.builder()
                .username("ai_oauth")
                .password("{noop}" + OAUTH_SENTINEL)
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
            "ai_suspended  , " + PASSWORD + "         , 403 , ACCOUNT_SUSPENDED",
            "ai_suspended  , " + WRONG_PASSWORD + "   , 401 , INVALID_CREDENTIALS",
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

    /** 로그인 → 현재 사용자 → 토큰 재발급 → 로그아웃 → 로그아웃한 토큰으로 재발급 실패. */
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

    // ===== 로그아웃 대체 경로(POST /auth/logout) =====

    /**
     * 로그아웃 대체 경로에는 리프레시 쿠키(Path=/api/auth)가 실리지 않는다. 액세스 토큰 쿠키(Path=/)로 그 로그인을 찾아 서버의
     * 리프레시 토큰도 폐기해야 한다. SPA 는 fetch 로 CSRF 쿠키 원문을 헤더에 실어 보낸다(http.ts logoutViaServerFallback).
     */
    @Test
    void 로그아웃_대체_경로도_리프레시_쿠키_없이_그_로그인의_리프레시_토큰을_폐기한다() throws Exception {
        LoginCookies login = loginCookies();
        Cookie xsrf = fetchXsrfCookie();

        MvcResult result = mockMvc.perform(apiPost("/auth/logout", xsrf).cookie(login.access()))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/"))
                .andReturn();
        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .anyMatch(c -> c.startsWith(CookieUtil.ACCESS_TOKEN + "=") && c.contains("Max-Age=0"));

        mockMvc.perform(apiPost("/api/auth/refresh", fetchXsrfCookie()).cookie(login.refresh()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("REFRESH_INVALID"));
    }

    // ===== 오류 응답: 경로와 관계없이 Problem JSON =====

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

    /** 로그아웃 대체 경로의 CSRF 실패도 같은 Problem 이라 SPA 가 토큰을 다시 받아 한 번 더 보낸다. */
    @Test
    void 로그아웃_대체_경로의_CSRF_실패도_403_CSRF_INVALID_Problem이다() throws Exception {
        mockMvc.perform(post("/auth/logout"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    /** 화면은 SPA 라 HTML 을 원하는 요청도 로그인 화면으로 리다이렉트하지 않는다. 예전 서버 렌더링 화면 경로는 404 다. */
    @Test
    void API_미인증은_401_Problem이고_예전_화면_경로는_리다이렉트_없이_404_Problem이다() throws Exception {
        mockMvc.perform(get("/api/me").accept(MediaType.TEXT_HTML))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(get("/my-page").accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(get("/records/new").queryParam("tmdbId", "1").accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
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
    void csrf_파라미터에_원문_토큰을_넣으면_403() throws Exception {
        LoginCookies login = loginCookies();
        Cookie xsrf = fetchXsrfCookie();

        mockMvc.perform(post("/api/auth/logout")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .cookie(xsrf, login.refresh())
                        .param("_csrf", xsrf.getValue()))
                .andExpect(status().isForbidden());
        assertThat(refreshTokenRepository.findAll())
                .filteredOn(token -> createdUserIds.contains(token.getUserId()))
                .noneMatch(RefreshToken::isRevoked);
    }

    /** {@code X-XSRF-TOKEN} 헤더는 쿠키 원문만 받는다. XOR 마스킹 값을 넣으면 거절한다. */
    @Test
    void 회원가입_API_헤더에_마스킹_토큰을_넣으면_403() throws Exception {
        Cookie xsrf = fetchXsrfCookie();
        String masked = maskedToken(xsrf.getValue());
        // 마스킹 값은 쿠키 원문과 다르다(BREACH 보호).
        assertThat(masked).isNotEqualTo(xsrf.getValue());

        mockMvc.perform(post("/api/auth/signup")
                        .cookie(xsrf)
                        .header("X-XSRF-TOKEN", masked)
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

    /** 다른 사용자가 닉네임으로 쓰는 값을 아이디로 가입해도 가입된다(기본 닉네임은 아이디와 무관). */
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
        assertThat(created.getNickname()).matches("관객_\\d{5}");
    }

    /**
     * OAuth2 실패는 SPA 로그인 화면이 읽는 안내 쿼리(?disabled, ?suspended, 취소·실패는 ?oauthError)로, 처음 로그인한 소셜 사용자는 회원가입 화면의 만 14세 확인(?social)으로, 성공은 기록 목록 화면으로
     * 보낸다. 쿼리 값은 설정에만 있고 요청에서 받지 않는다.
     */
    @Test
    void OAuth2_리다이렉트_기본값은_SPA_로그인_화면의_안내_쿼리다() {
        assertThat(oauth2Redirects).isEqualTo(new OAuth2RedirectProperties(
                "/records", "/auth/login?disabled", "/auth/login?suspended", "/auth/signup?social",
                "/auth/login?oauthError", "/auth/login?oauthError"));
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

    /** 쿠키 원문을 {@code csrf.spa()}가 폼 파라미터로 받는 XOR 마스킹 값으로 바꾼다(Spring Security 의 핸들러로 만든다). */
    private static String maskedToken(String raw) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        new XorCsrfTokenRequestAttributeHandler().handle(request, new MockHttpServletResponse(),
                () -> new DefaultCsrfToken("X-XSRF-TOKEN", "_csrf", raw));
        return ((CsrfToken) request.getAttribute(CsrfToken.class.getName())).getToken();
    }

    private static String signupJson(String username) {
        return "{\"username\":\"%s\",\"password\":\"pass12345\",\"passwordConfirm\":\"pass12345\",\"ageConfirmed\":true}"
                .formatted(username);
    }

    private static String loginJson(String username, String password) {
        return "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password);
    }

    private User formUser(String username, UserStatus status) {
        return User.builder()
                .username(username)
                .password(passwordEncoder.encode(PASSWORD))
                .status(status)
                .role("ROLE_USER")
                .build();
    }

    private void save(User user) {
        createdUserIds.add(userRepository.save(user).getId());
    }

    private record LoginCookies(Cookie access, Cookie refresh) {
    }
}
