package com.my.movierecord.auth.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.WebUtils;

import java.io.IOException;

/**
 * 예전 이름의 CSRF 쿠키({@code XSRF-TOKEN})가 실려 오면 응답에서 만료시킨다(CSRF 쿠키 이름 전환 2단계, docs/auth.md 3장).
 *
 * <p>Secure 쿠키를 쓰는 환경(운영)에서만 등록한다. 그 환경의 CSRF 쿠키는 {@code __Host-XSRF-TOKEN}이고 저장소는 예전 이름을
 * 읽지 않으므로, 예전 쿠키의 값은 CSRF 검사에 쓰이지 않는다. 이 필터는 브라우저에 남은 쿠키를 지우기만 한다. 로컬 http 는
 * {@code XSRF-TOKEN}이 지금 쓰는 쿠키라 등록하면 안 된다.
 *
 * <p>CSRF 검사보다 먼저 헤더를 붙이므로, 예전 값으로 보낸 요청이 403 이 되는 응답에서도 예전 쿠키가 지워진다.
 */
public class LegacyCsrfCookieRemovalFilter extends OncePerRequestFilter {

    public static final String LEGACY_COOKIE_NAME = "XSRF-TOKEN";

    /** 예전 쿠키는 {@code CookieCsrfTokenRepository} 기본값대로 {@code Path=/}(컨텍스트 경로 없음), Domain 없음이었다. */
    private static final String EXPIRED_LEGACY_COOKIE = ResponseCookie.from(LEGACY_COOKIE_NAME, "")
            .path("/")
            .maxAge(0)
            .secure(true)
            .build()
            .toString();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (WebUtils.getCookie(request, LEGACY_COOKIE_NAME) != null) {
            response.addHeader(HttpHeaders.SET_COOKIE, EXPIRED_LEGACY_COOKIE);
        }
        chain.doFilter(request, response);
    }
}
