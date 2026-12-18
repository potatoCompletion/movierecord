package com.my.movierecord.auth.handler;

import com.my.movierecord.auth.oauth.SocialSignupRequiredException;
import com.my.movierecord.auth.security.SocialSignupCookie;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.TokenPair;
import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.service.AuthSessionService;
import com.my.movierecord.config.OAuth2RedirectProperties;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * OAuth2 성공·실패 핸들러가 설정의 고정 경로로만 리다이렉트하는지 검증한다. IdP 오류 설명이나 요청 파라미터는
 * Location 에 들어가지 않아야 한다(open redirect·문구 주입 방지).
 */
class OAuth2LoginHandlerRedirectTest {

    /** application.properties 의 기본값(SPA 로그인 화면의 안내 쿼리)과 같은 값. */
    private static final OAuth2RedirectProperties CURRENT = new OAuth2RedirectProperties(
            "/records", "/auth/login?disabled", "/auth/login?suspended", "/auth/signup?social", "/auth/login?oauthError",
            "/auth/login?oauthError");

    /** 다른 값(예: 별도 콜백 화면). 설정만 바꾸면 대상이 바뀌는지 본다. */
    private static final OAuth2RedirectProperties SPA = new OAuth2RedirectProperties(
            "/auth/callback", "/auth/callback?error=account_pending", "/auth/callback?error=account_suspended",
            "/auth/callback?step=age", "/auth/callback?error=oauth_cancelled", "/auth/callback?error=oauth_failed");

    private static final SocialSignupCookie SIGNUP_COOKIE = new SocialSignupCookie(
            "test-secret-for-social-signup-cookie-32b+", false, Clock.fixed(Instant.parse("2026-12-18T00:00:00Z"), ZoneOffset.UTC));

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
            "account_pending   , /auth/login?disabled",
            "account_suspended , /auth/login?suspended",
            "access_denied     , /auth/login?oauthError",
            "missing_provider_id, /auth/login?oauthError",
            "unsupported_provider, /auth/login?oauthError",
    })
    void 실패_기본값은_현재_동작과_같다(String errorCode, String expected) throws Exception {
        assertThat(failureRedirect(CURRENT, oauthError(errorCode))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
            "account_pending   , /auth/callback?error=account_pending",
            "account_suspended , /auth/callback?error=account_suspended",
            "access_denied     , /auth/callback?error=oauth_cancelled",
            "invalid_token_response, /auth/callback?error=oauth_failed",
    })
    void 실패_대상은_설정으로_바꿀_수_있다(String errorCode, String expected) throws Exception {
        assertThat(failureRedirect(SPA, oauthError(errorCode))).isEqualTo(expected);
    }

    @Test
    void OAuth2_예외가_아닌_실패는_failed() throws Exception {
        assertThat(failureRedirect(SPA, new BadCredentialsException("x"))).isEqualTo(SPA.failed());
    }

    @Test
    void 오류_설명과_요청_파라미터는_Location에_들어가지_않는다() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/login/oauth2/code/google");
        request.setParameter("redirect", "https://evil.example");
        request.setParameter("continue", "//evil.example");
        MockHttpServletResponse response = new MockHttpServletResponse();
        OAuth2AuthenticationException exception = new OAuth2AuthenticationException(
                new OAuth2Error("account_pending", "<script>피싱 문구</script>", "https://evil.example/uri"));

        new OAuth2LoginFailureHandler(SPA, SIGNUP_COOKIE).onAuthenticationFailure(request, response, exception);

        assertThat(response.getRedirectedUrl()).isEqualTo("/auth/callback?error=account_pending");
    }

    /** 처음 로그인한 소셜 사용자: 계정 없이 서명 쿠키만 설정하고 만 14세 확인 화면으로 보낸다. 쿠키에 식별자 말고는 없다. */
    @Test
    void 가입이_필요한_소셜_사용자는_서명_쿠키와_함께_확인_화면으로_보낸다() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        new OAuth2LoginFailureHandler(CURRENT, SIGNUP_COOKIE).onAuthenticationFailure(new MockHttpServletRequest(), response,
                new SocialSignupRequiredException("GOOGLE", "g-123"));

        assertThat(response.getRedirectedUrl()).isEqualTo("/auth/signup?social");
        String setCookie = response.getHeader("Set-Cookie");
        assertThat(setCookie).startsWith(SocialSignupCookie.COOKIE_NAME + "=")
                .contains("HttpOnly", "Path=/api/auth/social-signup", "Max-Age=600", "SameSite=Lax")
                .doesNotContain("g-123");
        String value = setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';'));
        assertThat(SIGNUP_COOKIE.read(value))
                .contains(new SocialSignupCookie.PendingSocialSignup("GOOGLE", "g-123"));
    }

    @Test
    void 다른_실패는_가입_쿠키를_설정하지_않는다() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        new OAuth2LoginFailureHandler(CURRENT, SIGNUP_COOKIE).onAuthenticationFailure(new MockHttpServletRequest(), response,
                oauthError("account_pending"));

        assertThat(response.getHeader("Set-Cookie")).isNull();
    }

    @Test
    void 성공은_토큰_쿠키를_쓰고_설정의_고정_경로로_보낸다() throws Exception {
        AuthSessionService sessions = mock(AuthSessionService.class);
        given(sessions.establish(eq("google_1"), any())).willReturn(new AuthSessionService.AuthSession(
                User.builder().username("google_1").password("{noop}x").build(),
                new TokenPair("access", "refresh")));
        CookieUtil cookieUtil = new CookieUtil(false, 900, 1209600);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/login/oauth2/code/google");
        request.setParameter("redirect", "https://evil.example");
        MockHttpServletResponse response = new MockHttpServletResponse();
        CustomUserPrincipal principal = new CustomUserPrincipal("google_1", "닉", "ROLE_USER", Map.of("sub", "1"), "sub");

        new OAuth2LoginSuccessHandler(sessions, cookieUtil, CURRENT).onAuthenticationSuccess(request, response,
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));

        assertThat(response.getRedirectedUrl()).isEqualTo("/records");
        assertThat(response.getHeaders("Set-Cookie"))
                .anyMatch(c -> c.startsWith(CookieUtil.ACCESS_TOKEN + "=access"))
                .anyMatch(c -> c.startsWith(CookieUtil.REFRESH_TOKEN + "=refresh") && c.contains("Path=/api/auth"));
    }

    private static String failureRedirect(OAuth2RedirectProperties properties,
                                          org.springframework.security.core.AuthenticationException exception)
            throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        new OAuth2LoginFailureHandler(properties, SIGNUP_COOKIE)
                .onAuthenticationFailure(new MockHttpServletRequest(), response, exception);
        return response.getRedirectedUrl();
    }

    private static OAuth2AuthenticationException oauthError(String code) {
        return new OAuth2AuthenticationException(new OAuth2Error(code, "description", null));
    }
}
