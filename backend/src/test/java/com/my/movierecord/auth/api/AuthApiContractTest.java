package com.my.movierecord.auth.api;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.SignupForm;
import com.my.movierecord.auth.dto.TokenPair;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.exception.ExpiredRefreshTokenException;
import com.my.movierecord.auth.exception.InvalidRefreshTokenException;
import com.my.movierecord.auth.exception.AdminWithdrawalException;
import com.my.movierecord.auth.exception.SocialAccountExistsException;
import com.my.movierecord.auth.exception.UserAlreadyExistsException;
import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.security.JwtProvider;
import com.my.movierecord.auth.security.SocialSignupCookie;
import com.my.movierecord.auth.service.AccountWithdrawalService;
import com.my.movierecord.auth.service.AuthSessionService;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.auth.service.TokenService;
import com.my.movierecord.auth.service.UserService;
import com.my.movierecord.common.api.ApiProblems.FieldViolation;
import com.my.movierecord.common.api.FieldValidationException;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.config.TimeConfig;
import com.my.movierecord.support.SecurityTestConfig;
import jakarta.servlet.http.Cookie;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 인증 API 계약 테스트. 실제 {@code SecurityConfig}(csrf.spa, 엔트리포인트, 접근 거부 핸들러)로 요청하고, 응답이
 * {@code api/openapi.yaml}과 맞는지 openapi-request-validator로 검증한다.
 *
 * <p>CSRF 는 SPA 와 같은 방법을 쓴다: {@code GET /api/auth/csrf}가 준 {@code XSRF-TOKEN} 쿠키 값을 그대로
 * {@code X-XSRF-TOKEN} 헤더에 넣는다. 테스트 후처리기 {@code csrf()}는 쓰지 않는다. 이 후처리기는 공유 {@code CsrfFilter}의
 * 저장소를 세션 기반 테스트 저장소로 바꿔 두므로, 같은 클래스의 다른 테스트에서 {@code XSRF-TOKEN} 쿠키가 더 이상 발급되지 않는다.
 */
@WebMvcTest(AuthApiController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class, ActiveUsers.class, SocialSignupCookie.class, TimeConfig.class})
@ActiveProfiles("test")
// XSRF-TOKEN 쿠키 발급을 단언하므로, csrf() 후처리기가 저장소를 바꿔 둔 컨텍스트를 이어 받지 않게 새로 시작한다(docs/testing.md).
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class AuthApiContractTest {

    private static final String SPEC = Path.of(System.getProperty("openapi.spec", "../api/openapi.yaml"))
            .toAbsolutePath().normalize().toString();
    private static final String XSRF_COOKIE = "XSRF-TOKEN";
    private static final String XSRF_HEADER = "X-XSRF-TOKEN";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JwtProvider jwtProvider;

    @MockitoBean
    AuthenticationManager authenticationManager;

    @MockitoBean
    AuthSessionService authSessionService;

    @MockitoBean
    UserService userService;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    TokenService tokenService;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    @MockitoBean
    AccountWithdrawalService accountWithdrawalService;

    @Autowired
    SocialSignupCookie socialSignupCookie;

    // ===== GET /api/auth/csrf =====

    @Test
    void csrf_쿠키가_없으면_HttpOnly가_아닌_XSRF_TOKEN을_발급한다() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isNoContent())
                .andExpect(openApi().isValid(SPEC))
                .andReturn();

        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .singleElement()
                .satisfies(cookie -> assertThat(cookie).startsWith(XSRF_COOKIE + "=").contains("Path=/")
                        .doesNotContain("HttpOnly"));
    }

    @Test
    void csrf_쿠키가_이미_있으면_다시_설정하지_않는다() throws Exception {
        mockMvc.perform(get("/api/auth/csrf").cookie(new Cookie(XSRF_COOKIE, "existing")))
                .andExpect(status().isNoContent())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    // ===== POST /api/auth/login =====

    @Test
    void login_성공_200_토큰_쿠키와_현재_사용자() throws Exception {
        givenAuthenticated("alice");
        given(authSessionService.establish(eq("alice"), any()))
                .willReturn(new AuthSessionService.AuthSession(user(7L, "alice", "앨리스", "ROLE_USER", null),
                        new TokenPair("new-access", "new-refresh")));

        MvcResult result = mockMvc.perform(withCsrf(post("/api/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"pw-123456\"}"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.username").value("alice"))
                .andExpect(jsonPath("$.nickname").value("앨리스"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.provider").doesNotExist())
                .andReturn();

        List<String> setCookies = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(setCookies).anyMatch(c -> c.startsWith(CookieUtil.ACCESS_TOKEN + "=new-access")
                && c.contains("Path=/;") && c.contains("HttpOnly") && c.contains("SameSite=Lax"));
        assertThat(setCookies).anyMatch(c -> c.startsWith(CookieUtil.REFRESH_TOKEN + "=new-refresh")
                && c.contains("Path=/api/auth") && c.contains("HttpOnly") && c.contains("SameSite=Lax"));

        ArgumentCaptor<Authentication> request = ArgumentCaptor.forClass(Authentication.class);
        then(authenticationManager).should().authenticate(request.capture());
        assertThat(request.getValue().getName()).isEqualTo("alice");
        assertThat(request.getValue().getCredentials()).isEqualTo("pw-123456");
        then(authSessionService).should().establish("alice", null);
    }

    @Test
    void login_이전_리프레시_쿠키가_있으면_함께_넘겨_폐기하게_한다() throws Exception {
        givenAuthenticated("alice");
        given(authSessionService.establish(eq("alice"), any()))
                .willReturn(new AuthSessionService.AuthSession(user(7L, "alice", "앨리스", "ROLE_USER", null),
                        new TokenPair("a", "r")));

        mockMvc.perform(withCsrf(post("/api/auth/login"))
                        .cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "stale-refresh"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"pw-123456\"}"))
                .andExpect(status().isOk());

        then(authSessionService).should().establish("alice", "stale-refresh");
    }

    @Test
    void login_실패_401_INVALID_CREDENTIALS() throws Exception {
        given(authenticationManager.authenticate(any())).willThrow(new BadCredentialsException("bad"));

        loginExpectingProblem(401, "INVALID_CREDENTIALS");
    }

    @Test
    void login_승인대기_403_ACCOUNT_PENDING() throws Exception {
        given(authenticationManager.authenticate(any())).willThrow(new DisabledException("pending"));

        loginExpectingProblem(403, "ACCOUNT_PENDING");
    }

    @Test
    void login_이용_정지_403_ACCOUNT_SUSPENDED() throws Exception {
        given(authenticationManager.authenticate(any())).willThrow(new LockedException("suspended"));

        loginExpectingProblem(403, "ACCOUNT_SUSPENDED");
    }

    @Test
    void login_빈_필드_400_VALIDATION_FAILED() throws Exception {
        mockMvc.perform(withCsrf(post("/api/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\"}"))
                // 요청 자체가 스펙에 어긋나므로 openApi() 검증은 쓰지 않고 응답 형식만 본다.
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").exists())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("username", "password")))
                .andExpect(jsonPath("$.errors[*].code", containsInAnyOrder("NotBlank", "NotBlank")))
                .andExpect(jsonPath("$.errors[*].message", containsInAnyOrder("아이디를 입력해주세요.", "비밀번호를 입력해주세요.")));

        then(authenticationManager).shouldHaveNoInteractions();
    }

    @Test
    void login_서버쪽_인증_장애는_401로_가리지_않고_500_INTERNAL_ERROR() throws Exception {
        given(authenticationManager.authenticate(any()))
                .willThrow(new InternalAuthenticationServiceException("db down"));

        loginExpectingProblem(500, "INTERNAL_ERROR");
    }

    @Test
    void login_JSON이_아닌_Content_Type은_415_Problem() throws Exception {
        mockMvc.perform(withCsrf(post("/api/auth/login"))
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("username=alice"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"))
                .andExpect(jsonPath("$.instance").value("/api/auth/login"));

        then(authenticationManager).shouldHaveNoInteractions();
    }

    @Test
    void login_JSON이_아닌_본문_400_VALIDATION_FAILED() throws Exception {
        mockMvc.perform(withCsrf(post("/api/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void login_CSRF_헤더가_없으면_403_CSRF_INVALID() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .cookie(new Cookie(XSRF_COOKIE, "token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"pw-123456\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.instance").value("/api/auth/login"));

        then(authenticationManager).shouldHaveNoInteractions();
    }

    @Test
    void login_CSRF_헤더가_쿠키와_다르면_403_CSRF_INVALID() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .cookie(new Cookie(XSRF_COOKIE, "token"))
                        .header(XSRF_HEADER, "other-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"pw-123456\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    // ===== POST /api/auth/signup =====

    @Test
    void signup_성공_201_PENDING() throws Exception {
        mockMvc.perform(withCsrf(post("/api/auth/signup"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupJson("newuser", "pass1234", "pass1234")))
                .andExpect(status().isCreated())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.username").value("newuser"))
                .andExpect(jsonPath("$.status").value("PENDING"));

        ArgumentCaptor<SignupForm> form = ArgumentCaptor.forClass(SignupForm.class);
        then(userService).should().signup(form.capture());
        assertThat(form.getValue().getAgeConfirmed()).isTrue();
        assertThat(form.getValue().getUsername()).isEqualTo("newuser");
        assertThat(form.getValue().getPassword()).isEqualTo("pass1234");
    }

    @Test
    void signup_비밀번호_확인_불일치_400_mismatch() throws Exception {
        mockMvc.perform(withCsrf(post("/api/auth/signup"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupJson("newuser", "pass1234", "different")))
                .andExpect(status().isBadRequest())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("passwordConfirm"))
                .andExpect(jsonPath("$.errors[0].code").value("mismatch"))
                .andExpect(jsonPath("$.errors[0].message").value("비밀번호가 일치하지 않습니다."));

        then(userService).shouldHaveNoInteractions();
    }

    /**
     * 검증 규칙과 메시지는 {@code SignupForm} 한곳에서 온다. 메시지는 요청 언어와 관계없이 같은 한국어 문구여야 한다
     * (2단계 SPA 가 그대로 보여 준다).
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            짧은 아이디     | {"username":"ab","password":"pass1234","passwordConfirm":"pass1234","ageConfirmed":true}         | username        | Size         | 아이디는 3~20자 사이여야 합니다.
            예약 접두사     | {"username":"naver_abc","password":"pass1234","passwordConfirm":"pass1234","ageConfirmed":true}  | username        | Pattern      | 사용할 수 없는 아이디 형식입니다.
            짧은 비밀번호   | {"username":"newuser","password":"short","passwordConfirm":"short","ageConfirmed":true}           | password        | Size         | 비밀번호는 8~72자 사이여야 합니다.
            확인 불일치     | {"username":"newuser","password":"pass1234","passwordConfirm":"different","ageConfirmed":true}    | passwordConfirm | mismatch     | 비밀번호가 일치하지 않습니다.
            만14세_누락     | {"username":"newuser","password":"pass1234","passwordConfirm":"pass1234"}                         | ageConfirmed    | NotNull      | 만 14세 이상만 가입할 수 있습니다.
            만14세_false    | {"username":"newuser","password":"pass1234","passwordConfirm":"pass1234","ageConfirmed":false}    | ageConfirmed    | AssertTrue   | 만 14세 이상만 가입할 수 있습니다.
            """)
    void signup_검증_오류는_SignupForm의_code와_한국어_메시지(String caseName, String body, String field, String code,
                                                    String message) throws Exception {
        for (String language : new String[] {"ko-KR", "en-US"}) {
            mockMvc.perform(withCsrf(post("/api/auth/signup"))
                            .header(HttpHeaders.ACCEPT_LANGUAGE, language)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors", hasSize(1)))
                    .andExpect(jsonPath("$.errors[0].field").value(field))
                    .andExpect(jsonPath("$.errors[0].code").value(code))
                    .andExpect(jsonPath("$.errors[0].message").value(message));
        }

        then(userService).shouldHaveNoInteractions();
    }

    /** BCrypt 는 72바이트를 넘는 비밀번호를 해시하지 못한다. 한글 25자(75바이트)는 72자 이내지만 400 이어야 한다(500 아님). */
    @Test
    void signup_72바이트를_넘는_비밀번호는_400_Utf8MaxBytes() throws Exception {
        String password = "가".repeat(25);

        mockMvc.perform(withCsrf(post("/api/auth/signup"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupJson("newuser", password, password)))
                .andExpect(status().isBadRequest())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("password"))
                .andExpect(jsonPath("$.errors[0].code").value("Utf8MaxBytes"));

        then(userService).shouldHaveNoInteractions();
    }

    @Test
    void signup_중복_아이디_409_USERNAME_TAKEN() throws Exception {
        willThrow(new UserAlreadyExistsException("existing")).given(userService).signup(any());

        mockMvc.perform(withCsrf(post("/api/auth/signup"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupJson("existing", "pass1234", "pass1234")))
                .andExpect(status().isConflict())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));
    }

    // ===== POST /api/auth/refresh =====

    @Test
    void refresh_성공_204_새_쿠키() throws Exception {
        given(tokenService.refresh("old-refresh")).willReturn(new TokenPair("new-access", "new-refresh"));

        MvcResult result = mockMvc.perform(withCsrf(post("/api/auth/refresh"))
                        .cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "old-refresh")))
                .andExpect(status().isNoContent())
                .andExpect(openApi().isValid(SPEC))
                .andReturn();

        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .anyMatch(c -> c.startsWith(CookieUtil.ACCESS_TOKEN + "=new-access") && c.contains("HttpOnly"))
                .anyMatch(c -> c.startsWith(CookieUtil.REFRESH_TOKEN + "=new-refresh")
                        && c.contains("Path=/api/auth") && c.contains("HttpOnly"));
    }

    /** 비로그인 방문자의 SPA 가 늘 보내는 요청이라 경고 로그를 남기지 않는다(debug). */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void refresh_쿠키가_없으면_401_REFRESH_INVALID_이고_경고로그를_남기지_않는다(CapturedOutput output) throws Exception {
        mockMvc.perform(withCsrf(post("/api/auth/refresh")))
                .andExpect(status().isUnauthorized())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("REFRESH_INVALID"));

        then(tokenService).shouldHaveNoInteractions();
        assertThat(output.getAll().lines())
                .noneMatch(line -> line.contains("WARN") && line.contains("Missing refresh token cookie"));
    }

    /** 폐기·재사용·만료 같은 실패는 지금처럼 경고로 남긴다. */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void refresh_쓸_수_없는_토큰은_경고로그를_남긴다(CapturedOutput output) throws Exception {
        willThrow(new InvalidRefreshTokenException("Refresh token reuse detected")).given(tokenService).refresh(any());

        mockMvc.perform(withCsrf(post("/api/auth/refresh"))
                        .cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "reused")))
                .andExpect(status().isUnauthorized());

        assertThat(output.getAll().lines())
                .anyMatch(line -> line.contains("WARN") && line.contains("Refresh token reuse detected"));
    }

    @Test
    void refresh_401이면_쓸_수_없는_리프레시_쿠키를_지운다() throws Exception {
        willThrow(new InvalidRefreshTokenException("unknown")).given(tokenService).refresh(any());

        MvcResult result = mockMvc.perform(withCsrf(post("/api/auth/refresh"))
                        .cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "dead")))
                .andExpect(status().isUnauthorized())
                .andExpect(openApi().isValid(SPEC))
                .andReturn();

        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .singleElement()
                .satisfies(c -> assertThat(c).startsWith(CookieUtil.REFRESH_TOKEN + "=;")
                        .contains("Path=/api/auth;", "Max-Age=0", "HttpOnly"));
    }

    @Test
    void refresh_재사용_탐지_401_REFRESH_INVALID_사유는_본문에_없다() throws Exception {
        willThrow(new InvalidRefreshTokenException("Refresh token reuse detected")).given(tokenService).refresh(any());

        mockMvc.perform(withCsrf(post("/api/auth/refresh"))
                        .cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "revoked")))
                .andExpect(status().isUnauthorized())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("REFRESH_INVALID"))
                .andExpect(content().string(not(containsString("reuse"))));
    }

    @Test
    void refresh_만료_401_REFRESH_EXPIRED() throws Exception {
        willThrow(new ExpiredRefreshTokenException("expired")).given(tokenService).refresh(any());

        mockMvc.perform(withCsrf(post("/api/auth/refresh"))
                        .cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "expired")))
                .andExpect(status().isUnauthorized())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("REFRESH_EXPIRED"));
    }

    @Test
    void refresh_CSRF_없으면_403_CSRF_INVALID() throws Exception {
        mockMvc.perform(post("/api/auth/refresh").cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "old-refresh")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        then(tokenService).shouldHaveNoInteractions();
    }

    // ===== POST /api/auth/logout =====

    @Test
    void logout_204_토큰_폐기와_새_이전_Path_쿠키_삭제() throws Exception {
        MvcResult result = mockMvc.perform(withCsrf(post("/api/auth/logout"))
                        .cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "some-refresh")))
                .andExpect(status().isNoContent())
                .andExpect(openApi().isValid(SPEC))
                .andReturn();

        then(tokenService).should().revoke("some-refresh");
        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .anyMatch(c -> c.startsWith(CookieUtil.ACCESS_TOKEN + "=;") && c.contains("Path=/;")
                        && c.contains("Max-Age=0"))
                .anyMatch(c -> c.startsWith(CookieUtil.REFRESH_TOKEN + "=;") && c.contains("Path=/api/auth;")
                        && c.contains("Max-Age=0"))
                .anyMatch(c -> c.startsWith(CookieUtil.REFRESH_TOKEN + "=;") && c.contains("Path=/auth;")
                        && c.contains("Max-Age=0"));
    }

    @Test
    void logout_리프레시_쿠키가_없어도_204() throws Exception {
        mockMvc.perform(withCsrf(post("/api/auth/logout")))
                .andExpect(status().isNoContent());

        then(tokenService).should(never()).revoke(any());
    }

    @Test
    void logout_CSRF_없으면_403_CSRF_INVALID() throws Exception {
        mockMvc.perform(post("/api/auth/logout").cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "some-refresh")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        then(tokenService).shouldHaveNoInteractions();
    }

    /**
     * 본문 없는 성공 응답(204)의 오류 형식은 problem+json 뿐이라 {@code Accept: application/json}만 보내면 매핑이 맞지 않는다.
     * 500 이 아니라 406 이어야 하고, 스펙 설명대로 problem+json 을 함께 받으면 정상 동작한다.
     */
    @Test
    void 본문없는_엔드포인트에_JSON만_받겠다고_하면_406이고_problem_json을_함께_받으면_204() throws Exception {
        mockMvc.perform(withCsrf(post("/api/auth/logout")).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotAcceptable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NOT_ACCEPTABLE"));
        then(tokenService).shouldHaveNoInteractions();

        mockMvc.perform(withCsrf(post("/api/auth/logout"))
                        .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isNoContent());
    }

    // ===== GET /api/me =====

    @Test
    void me_200_닉네임은_토큰이_아니라_DB_값() throws Exception {
        String accessToken = jwtProvider.createAccessToken("bob", 9L, "ROLE_ADMIN", "옛닉네임", null);
        given(userRepository.findByUsername("bob"))
                .willReturn(Optional.of(user(9L, "bob", "새닉네임", "ROLE_ADMIN", "GOOGLE")));

        mockMvc.perform(get("/api/me").cookie(new Cookie(CookieUtil.ACCESS_TOKEN, accessToken)))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.username").value("bob"))
                .andExpect(jsonPath("$.nickname").value("새닉네임"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.provider").value("GOOGLE"));
    }

    @Test
    void me_미인증_401_UNAUTHENTICATED_HTML을_원해도_리다이렉트하지_않는다() throws Exception {
        mockMvc.perform(get("/api/me").accept(MediaType.TEXT_HTML))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.instance").value("/api/me"));

        then(userRepository).shouldHaveNoInteractions();
    }

    @Test
    void me_토큰의_사용자가_이용_정지됐으면_401_UNAUTHENTICATED() throws Exception {
        String accessToken = jwtProvider.createAccessToken("gone", 3L, "ROLE_USER", "정지자", null);
        User suspended = user(3L, "gone", "정지자", "ROLE_USER", null);
        ReflectionTestUtils.setField(suspended, "status", UserStatus.SUSPENDED);
        given(userRepository.findByUsername("gone")).willReturn(Optional.of(suspended));

        mockMvc.perform(get("/api/me").cookie(new Cookie(CookieUtil.ACCESS_TOKEN, accessToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    /** 탈퇴로 행이 지워진 뒤 같은 아이디로 새로 가입한 계정에는 예전 액세스 토큰이 통하지 않는다(토큰의 회원 id 가 다르다). */
    @Test
    void me_같은_아이디의_다른_회원_id면_401_UNAUTHENTICATED() throws Exception {
        String accessToken = jwtProvider.createAccessToken("reused", 3L, "ROLE_USER", "예전", null);
        given(userRepository.findByUsername("reused")).willReturn(Optional.of(user(9L, "reused", "새회원", "ROLE_USER", null)));

        mockMvc.perform(get("/api/me").cookie(new Cookie(CookieUtil.ACCESS_TOKEN, accessToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    /** 회원 id 클레임이 없는 액세스 토큰은 인증에 쓰지 않는다. 재발급으로 새 토큰을 받는다. */
    @Test
    void me_회원_id_클레임이_없는_토큰은_401_UNAUTHENTICATED() throws Exception {
        String accessToken = jwtProvider.createAccessToken("no_uid", null, "ROLE_USER", "예전", null);
        given(userRepository.findByUsername("no_uid")).willReturn(Optional.of(user(5L, "no_uid", "예전", "ROLE_USER", null)));

        mockMvc.perform(get("/api/me").cookie(new Cookie(CookieUtil.ACCESS_TOKEN, accessToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mockMvc.perform(withCsrf(post("/api/me/withdrawal"))
                        .cookie(new Cookie(CookieUtil.ACCESS_TOKEN, accessToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"pw-123456\"}"))
                .andExpect(status().isUnauthorized());

        then(accountWithdrawalService).shouldHaveNoInteractions();
    }

    // ===== POST /api/auth/social-signup =====

    @Test
    void socialSignup_성공_201_PENDING_쿠키를_지운다() throws Exception {
        Cookie pending = socialSignupCookie("NAVER", "naver-id-1");

        MvcResult result = mockMvc.perform(withCsrf(post("/api/auth/social-signup")).cookie(pending)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ageConfirmed\":true}"))
                .andExpect(status().isCreated())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.username").doesNotExist())
                .andReturn();

        then(userService).should().socialSignup("NAVER", "naver-id-1");
        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .anySatisfy(c -> assertThat(c).startsWith(SocialSignupCookie.COOKIE_NAME + "=;").contains("Max-Age=0"));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            누락  | {}                      | NotNull
            false | {"ageConfirmed":false}  | AssertTrue
            """)
    void socialSignup_만_14세_확인이_없으면_400_계정을_만들지_않고_쿠키는_남긴다(String caseName, String body, String code)
            throws Exception {
        MvcResult result = mockMvc.perform(withCsrf(post("/api/auth/social-signup"))
                        .cookie(socialSignupCookie("GOOGLE", "g-1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("ageConfirmed"))
                .andExpect(jsonPath("$.errors[0].code").value(code))
                .andExpect(jsonPath("$.errors[0].message").value("만 14세 이상만 가입할 수 있습니다."))
                .andReturn();

        then(userService).shouldHaveNoInteractions();
        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .noneMatch(c -> c.startsWith(SocialSignupCookie.COOKIE_NAME + "="));
    }

    @Test
    void socialSignup_쿠키가_없으면_400_SOCIAL_SIGNUP_EXPIRED() throws Exception {
        mockMvc.perform(withCsrf(post("/api/auth/social-signup"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ageConfirmed\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("SOCIAL_SIGNUP_EXPIRED"));

        then(userService).shouldHaveNoInteractions();
    }

    @Test
    void socialSignup_위조한_쿠키는_400_SOCIAL_SIGNUP_EXPIRED_쿠키를_지운다() throws Exception {
        Cookie forged = new Cookie(SocialSignupCookie.COOKIE_NAME, socialSignupCookie("GOOGLE", "g-1").getValue() + "x");

        MvcResult result = mockMvc.perform(withCsrf(post("/api/auth/social-signup")).cookie(forged)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ageConfirmed\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SOCIAL_SIGNUP_EXPIRED"))
                .andReturn();

        then(userService).shouldHaveNoInteractions();
        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .anySatisfy(c -> assertThat(c).startsWith(SocialSignupCookie.COOKIE_NAME + "=;").contains("Max-Age=0"));
    }

    @Test
    void socialSignup_이미_가입한_계정은_409_SOCIAL_ACCOUNT_EXISTS() throws Exception {
        willThrow(new SocialAccountExistsException()).given(userService).socialSignup("GOOGLE", "g-1");

        mockMvc.perform(withCsrf(post("/api/auth/social-signup")).cookie(socialSignupCookie("GOOGLE", "g-1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ageConfirmed\":true}"))
                .andExpect(status().isConflict())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("SOCIAL_ACCOUNT_EXISTS"));
    }

    @Test
    void socialSignup_CSRF_토큰이_없으면_403() throws Exception {
        mockMvc.perform(post("/api/auth/social-signup").cookie(socialSignupCookie("GOOGLE", "g-1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ageConfirmed\":true}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        then(userService).shouldHaveNoInteractions();
    }

    // ===== POST /api/me/withdrawal =====

    @Test
    void withdraw_성공_204_인증_쿠키를_지운다() throws Exception {
        MvcResult result = mockMvc.perform(withCsrf(post("/api/me/withdrawal"))
                        .cookie(accessCookie("alice", 1L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"pw-123456\"}"))
                .andExpect(status().isNoContent())
                .andExpect(openApi().isValid(SPEC))
                .andReturn();

        then(accountWithdrawalService).should().withdraw("alice", "pw-123456", null);
        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .anySatisfy(c -> assertThat(c).startsWith(CookieUtil.ACCESS_TOKEN + "=;").contains("Max-Age=0"))
                .anySatisfy(c -> assertThat(c).startsWith(CookieUtil.REFRESH_TOKEN + "=;").contains("Max-Age=0"));
    }

    @Test
    void withdraw_비로그인은_401() throws Exception {
        mockMvc.perform(withCsrf(post("/api/me/withdrawal"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"pw-123456\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        then(accountWithdrawalService).shouldHaveNoInteractions();
    }

    @Test
    void withdraw_CSRF_토큰이_없으면_403() throws Exception {
        mockMvc.perform(post("/api/me/withdrawal")
                        .cookie(accessCookie("alice", 1L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"pw-123456\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        then(accountWithdrawalService).shouldHaveNoInteractions();
    }

    @Test
    void withdraw_본인_확인_실패는_400이고_쿠키를_지우지_않는다() throws Exception {
        willThrow(new FieldValidationException(List.of(new FieldViolation("password", "mismatch", "비밀번호가 맞지 않습니다."))))
                .given(accountWithdrawalService).withdraw(any(), any(), any());

        MvcResult result = mockMvc.perform(withCsrf(post("/api/me/withdrawal"))
                        .cookie(accessCookie("alice", 1L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"wrong\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("password"))
                .andExpect(jsonPath("$.errors[0].code").value("mismatch"))
                .andReturn();

        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .noneMatch(c -> c.startsWith(CookieUtil.ACCESS_TOKEN + "="));
    }

    @Test
    void withdraw_관리자는_409_CANNOT_WITHDRAW_ADMIN() throws Exception {
        willThrow(new AdminWithdrawalException()).given(accountWithdrawalService).withdraw(any(), any(), any());

        mockMvc.perform(withCsrf(post("/api/me/withdrawal"))
                        .cookie(accessCookie("admin", 1L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"pw-123456\"}"))
                .andExpect(status().isConflict())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("CANNOT_WITHDRAW_ADMIN"));
    }

    /** 다른 회원을 지정하는 값은 받지 않는다. 본문에 id 를 넣어도 대상은 토큰의 본인이다. */
    @Test
    void withdraw_본문의_회원_id는_무시하고_토큰의_본인만_처리한다() throws Exception {
        mockMvc.perform(withCsrf(post("/api/me/withdrawal"))
                        .cookie(accessCookie("alice", 1L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"pw-123456\",\"userId\":2,\"username\":\"bob\"}"))
                .andExpect(status().isNoContent());

        then(accountWithdrawalService).should().withdraw("alice", "pw-123456", null);
    }

    // ===== 도우미 =====

    /** SPA 와 같은 방식으로 CSRF 토큰을 받아 쿠키와 헤더에 싣는다. */
    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) throws Exception {
        Cookie xsrf = mockMvc.perform(get("/api/auth/csrf")).andReturn().getResponse().getCookie(XSRF_COOKIE);
        assertThat(xsrf).as("GET /api/auth/csrf 가 XSRF-TOKEN 쿠키를 줘야 한다").isNotNull();
        return request.cookie(xsrf).header(XSRF_HEADER, xsrf.getValue());
    }

    private Cookie socialSignupCookie(String provider, String providerId) {
        String value = socialSignupCookie.issue(provider, providerId).getValue();
        return new Cookie(SocialSignupCookie.COOKIE_NAME, value);
    }

    private Cookie accessCookie(String username, Long userId) {
        return new Cookie(CookieUtil.ACCESS_TOKEN, jwtProvider.createAccessToken(username, userId, "ROLE_USER", username, "sid"));
    }

    private void loginExpectingProblem(int status, String code) throws Exception {
        mockMvc.perform(withCsrf(post("/api/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"pw-123456\"}"))
                .andExpect(status().is(status))
                .andExpect(openApi().isValid(SPEC))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(result -> assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                        .noneMatch(c -> c.startsWith(CookieUtil.ACCESS_TOKEN + "=")
                                || c.startsWith(CookieUtil.REFRESH_TOKEN + "=")));

        then(authSessionService).shouldHaveNoInteractions();
    }

    private void givenAuthenticated(String username) {
        CustomUserPrincipal principal = new CustomUserPrincipal(username, null, username, "ROLE_USER");
        given(authenticationManager.authenticate(any()))
                .willReturn(UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
    }

    private static String signupJson(String username, String password, String passwordConfirm) {
        return """
                {"username":"%s","password":"%s","passwordConfirm":"%s","ageConfirmed":true}
                """.formatted(username, password, passwordConfirm);
    }

    private static User user(Long id, String username, String nickname, String role, String provider) {
        User user = User.builder()
                .username(username)
                .password("{noop}x")
                .nickname(nickname)
                .status(UserStatus.ACTIVE)
                .role(role)
                .provider(provider)
                .build();
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
