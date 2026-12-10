package com.my.movierecord.auth.security;

import com.my.movierecord.auth.dto.TokenPair;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * 인증 쿠키(ACCESS_TOKEN/REFRESH_TOKEN) 생성·삭제·조회 헬퍼.
 *
 * <p>둘 다 {@code HttpOnly}. {@code Secure}는 prod(https)에서만 true. OAuth2 외부 IdP 리다이렉트
 * 이후에도 쿠키가 설정되도록 {@code SameSite=Lax}를 쓴다. 리프레시 쿠키는 노출 최소화를 위해
 * {@code Path=/api/auth}로 스코프를 좁혀 토큰 재발급·로그아웃 API({@code /api/auth/*})에만 전송된다.
 *
 * <p>예전 리프레시 쿠키는 {@code Path=/auth}였다. 이 쿠키는 새 경로로 전송되지 않으므로 서버에서 폐기할 수 없고
 * (14일 뒤 자연 만료), 로그아웃할 때 {@code Max-Age=0}으로 브라우저에서만 지운다.
 */
@Component
public class CookieUtil {

    public static final String ACCESS_TOKEN = "ACCESS_TOKEN";
    public static final String REFRESH_TOKEN = "REFRESH_TOKEN";

    static final String ACCESS_PATH = "/";
    static final String REFRESH_PATH = "/api/auth";
    /** 리프레시 쿠키의 이전 Path. 로그아웃 때 남은 쿠키를 지우는 데만 쓴다. */
    static final String LEGACY_REFRESH_PATH = "/auth";
    private static final String SAME_SITE = "Lax";

    private final boolean secure;
    private final Duration accessTtl;
    private final Duration refreshTtl;

    public CookieUtil(@Value("${app.cookie.secure:false}") boolean secure,
                      @Value("${app.jwt.access-token-ttl-seconds:900}") long accessTtlSeconds,
                      @Value("${app.jwt.refresh-token-ttl-seconds:1209600}") long refreshTtlSeconds) {
        this.secure = secure;
        this.accessTtl = Duration.ofSeconds(accessTtlSeconds);
        this.refreshTtl = Duration.ofSeconds(refreshTtlSeconds);
    }

    /** 토큰 쌍을 담는 두 쿠키. */
    public List<ResponseCookie> tokenCookies(TokenPair tokens) {
        return List.of(
                cookie(ACCESS_TOKEN, tokens.accessToken(), ACCESS_PATH, accessTtl),
                cookie(REFRESH_TOKEN, tokens.refreshToken(), REFRESH_PATH, refreshTtl));
    }

    /** 인증 쿠키를 모두 지우는 쿠키(Max-Age=0). 이전 Path 의 리프레시 쿠키도 포함한다. */
    public List<ResponseCookie> clearingCookies() {
        return List.of(
                cookie(ACCESS_TOKEN, "", ACCESS_PATH, Duration.ZERO),
                cookie(REFRESH_TOKEN, "", REFRESH_PATH, Duration.ZERO),
                cookie(REFRESH_TOKEN, "", LEGACY_REFRESH_PATH, Duration.ZERO));
    }

    /** 리프레시 쿠키만 지우는 쿠키(Max-Age=0). 토큰 재발급이 실패했을 때 쓴다. */
    public ResponseCookie clearingRefreshCookie() {
        return cookie(REFRESH_TOKEN, "", REFRESH_PATH, Duration.ZERO);
    }

    public void writeTokens(HttpServletResponse response, TokenPair tokens) {
        tokenCookies(tokens).forEach(cookie -> response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString()));
    }

    public void clearTokens(HttpServletResponse response) {
        clearingCookies().forEach(cookie -> response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString()));
    }

    public Optional<String> readAccessToken(HttpServletRequest request) {
        return readCookie(request, ACCESS_TOKEN);
    }

    public Optional<String> readRefreshToken(HttpServletRequest request) {
        return readCookie(request, REFRESH_TOKEN);
    }

    private ResponseCookie cookie(String name, String value, String path, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(secure)
                .path(path)
                .maxAge(maxAge)
                .sameSite(SAME_SITE)
                .build();
    }

    private Optional<String> readCookie(HttpServletRequest request, String name) {
        if (request.getCookies() == null) {
            return Optional.empty();
        }
        for (jakarta.servlet.http.Cookie cookie : request.getCookies()) {
            if (name.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return Optional.of(cookie.getValue());
            }
        }
        return Optional.empty();
    }
}
