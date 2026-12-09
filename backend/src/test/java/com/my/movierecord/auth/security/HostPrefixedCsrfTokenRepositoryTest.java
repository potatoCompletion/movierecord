package com.my.movierecord.auth.security;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.DeferredCsrfToken;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HostPrefixedCsrfTokenRepositoryTest {

    private static final String COOKIE = "__Host-XSRF-TOKEN";
    private static final String LEGACY = "XSRF-TOKEN";

    private final HostPrefixedCsrfTokenRepository repository = new HostPrefixedCsrfTokenRepository();

    @Test
    @DisplayName("쿠키가 없으면 새 토큰을 __Host- 쿠키(Secure, Path=/, Domain 없음, HttpOnly 아님)로 설정한다")
    void generatesHostPrefixedCookie() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        DeferredCsrfToken deferred = repository.loadDeferredToken(request, response);
        CsrfToken token = deferred.get();

        assertThat(deferred.isGenerated()).isTrue();
        assertThat(token.getHeaderName()).isEqualTo("X-XSRF-TOKEN");
        assertThat(token.getParameterName()).isEqualTo("_csrf");
        Cookie cookie = response.getCookie(COOKIE);
        assertThat(cookie).isNotNull();
        assertThat(cookie.getValue()).isEqualTo(token.getToken());
        assertThat(cookie.getSecure()).isTrue();
        assertThat(cookie.getPath()).isEqualTo("/");
        assertThat(cookie.getDomain()).isNull();
        assertThat(cookie.isHttpOnly()).isFalse();
    }

    @Test
    @DisplayName("__Host- 쿠키가 있으면 그 값을 쓰고 아무 쿠키도 설정하지 않는다")
    void loadsExistingCookie() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(COOKIE, "current"), new Cookie(LEGACY, "legacy"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        DeferredCsrfToken deferred = repository.loadDeferredToken(request, response);

        assertThat(deferred.get().getToken()).isEqualTo("current");
        assertThat(deferred.isGenerated()).isFalse();
        assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
        assertThat(repository.loadToken(request).getToken()).isEqualTo("current");
    }

    @Test
    @DisplayName("전환: 예전 이름 쿠키만 있으면 그 값을 받아 새 이름으로 옮기고 예전 쿠키를 지운다(403 없음)")
    void migratesLegacyCookie() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(LEGACY, "legacy"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        DeferredCsrfToken deferred = repository.loadDeferredToken(request, response);

        assertThat(deferred.get().getToken()).isEqualTo("legacy");
        assertThat(deferred.isGenerated()).isFalse();
        assertThat(response.getCookie(COOKIE).getValue()).isEqualTo("legacy");
        List<String> setCookies = response.getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(setCookies).anyMatch(c -> c.startsWith(LEGACY + "=;") && c.contains("Max-Age=0")
                && c.contains("Path=/"));
    }

    @Test
    @DisplayName("빈 값 쿠키는 없는 것으로 본다")
    void ignoresBlankCookies() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(COOKIE, ""), new Cookie(LEGACY, ""));
        MockHttpServletResponse response = new MockHttpServletResponse();

        DeferredCsrfToken deferred = repository.loadDeferredToken(request, response);

        assertThat(deferred.isGenerated()).isTrue();
        assertThat(deferred.get().getToken()).isNotBlank();
    }

    @Test
    @DisplayName("토큰을 지운 요청(saveToken(null))에서는 예전 쿠키로 되살리지 않는다")
    void doesNotFallBackAfterRemoval() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(LEGACY, "legacy"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        repository.saveToken(null, request, response);
        DeferredCsrfToken deferred = repository.loadDeferredToken(request, response);

        assertThat(deferred.isGenerated()).isTrue();
        assertThat(deferred.get().getToken()).isNotEqualTo("legacy");
    }

    @Test
    @DisplayName("Secure 쿠키를 쓰지 않는 환경(로컬 http)은 기존 XSRF-TOKEN 저장소 그대로")
    void plainRepositoryWhenNotSecure() {
        CsrfTokenRepository plain = HostPrefixedCsrfTokenRepository.forCookieSecure(false);
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        plain.loadDeferredToken(request, response).get();

        assertThat(plain).isInstanceOf(CookieCsrfTokenRepository.class);
        assertThat(response.getCookie(LEGACY)).isNotNull();
        assertThat(response.getCookie(LEGACY).isHttpOnly()).isFalse();
        assertThat(HostPrefixedCsrfTokenRepository.forCookieSecure(true))
                .isInstanceOf(HostPrefixedCsrfTokenRepository.class);
    }
}
