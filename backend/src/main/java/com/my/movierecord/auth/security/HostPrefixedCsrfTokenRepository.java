package com.my.movierecord.auth.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.security.web.csrf.DeferredCsrfToken;
import org.springframework.web.util.WebUtils;

/**
 * CSRF 토큰 쿠키를 {@code __Host-XSRF-TOKEN}(Secure, {@code Path=/}, Domain 없음, HttpOnly 아님)으로 두는 저장소.
 * 쿠키 이름 말고는 {@code csrf.spa()}의 저장소({@link CookieCsrfTokenRepository#withHttpOnlyFalse()})와 같다.
 *
 * <p>접두사가 붙은 쿠키는 브라우저가 Secure·{@code Path=/}·Domain 없음일 때만 받으므로, 다른 서브도메인이나 http 응답이
 * 같은 이름의 쿠키를 심을 수 없다. Secure 쿠키를 쓰는 환경({@code app.cookie.secure=true})에서만 쓴다
 * ({@link #forCookieSecure(boolean)}). 로컬 http 에서는 Safari 가 Secure 쿠키를 받지 않으므로 기존 {@code XSRF-TOKEN}을 쓴다.
 *
 * <p>전환: 예전 이름({@code XSRF-TOKEN}) 쿠키만 있는 요청은 그 값을 토큰으로 받고, 같은 응답에서 새 이름으로 옮긴 뒤 예전
 * 쿠키를 지운다. 배포 전에 받은 쿠키나 열어 둔 화면의 폼({@code _csrf})이 403 이 되지 않게 하려는 것이다. 새 이름 쿠키가
 * 있으면 예전 쿠키는 보지 않는다. 전환이 끝나면 이 대체 경로는 없앤다(docs/auth.md 3장).
 */
public final class HostPrefixedCsrfTokenRepository implements CsrfTokenRepository {

    public static final String COOKIE_NAME = "__Host-XSRF-TOKEN";
    /** 예전 쿠키 이름. 전환 중 대체 경로와 삭제에만 쓴다. */
    static final String LEGACY_COOKIE_NAME = "XSRF-TOKEN";
    private static final String HEADER_NAME = "X-XSRF-TOKEN";
    private static final String PARAMETER_NAME = "_csrf";
    private static final String REMOVED_ATTRIBUTE = HostPrefixedCsrfTokenRepository.class.getName() + ".REMOVED";

    private final CookieCsrfTokenRepository delegate = CookieCsrfTokenRepository.withHttpOnlyFalse();

    public HostPrefixedCsrfTokenRepository() {
        delegate.setCookieName(COOKIE_NAME);
        delegate.setHeaderName(HEADER_NAME);
        delegate.setParameterName(PARAMETER_NAME);
        delegate.setCookiePath("/");
        // request.isSecure() 는 프록시 뒤에서 false 일 수 있다. 접두사 쿠키는 Secure 가 빠지면 브라우저가 버리므로 고정한다.
        delegate.setCookieCustomizer(cookie -> cookie.secure(true));
    }

    /** Secure 쿠키를 쓰는 환경이면 이 저장소, 아니면 {@code csrf.spa()}와 같은 기존 저장소({@code XSRF-TOKEN}). */
    public static CsrfTokenRepository forCookieSecure(boolean cookieSecure) {
        return cookieSecure ? new HostPrefixedCsrfTokenRepository() : CookieCsrfTokenRepository.withHttpOnlyFalse();
    }

    @Override
    public CsrfToken generateToken(HttpServletRequest request) {
        return delegate.generateToken(request);
    }

    @Override
    public void saveToken(@Nullable CsrfToken token, HttpServletRequest request, HttpServletResponse response) {
        delegate.saveToken(token, request, response);
        if (token == null) {
            request.setAttribute(REMOVED_ATTRIBUTE, Boolean.TRUE);
        } else {
            request.removeAttribute(REMOVED_ATTRIBUTE);
        }
    }

    /** 새 이름 쿠키만 본다. 예전 이름 쿠키는 {@link #loadDeferredToken}에서 옮길 때만 읽는다. */
    @Override
    public @Nullable CsrfToken loadToken(HttpServletRequest request) {
        return delegate.loadToken(request);
    }

    @Override
    public DeferredCsrfToken loadDeferredToken(HttpServletRequest request, HttpServletResponse response) {
        return new MigratingDeferredCsrfToken(request, response);
    }

    private @Nullable String legacyValue(HttpServletRequest request) {
        if (Boolean.TRUE.equals(request.getAttribute(REMOVED_ATTRIBUTE))) {
            return null;
        }
        jakarta.servlet.http.Cookie cookie = WebUtils.getCookie(request, LEGACY_COOKIE_NAME);
        return cookie == null || cookie.getValue() == null || cookie.getValue().isEmpty() ? null : cookie.getValue();
    }

    private static void expireLegacyCookie(HttpServletResponse response) {
        // 예전 쿠키는 CookieCsrfTokenRepository 기본값대로 Path=/(컨텍스트 경로 없음)였다.
        ResponseCookie expired = ResponseCookie.from(LEGACY_COOKIE_NAME, "").path("/").maxAge(0).secure(true).build();
        response.addHeader(HttpHeaders.SET_COOKIE, expired.toString());
    }

    /** {@code RepositoryDeferredCsrfToken}과 같고, 새 이름 쿠키가 없을 때 예전 이름 쿠키를 옮기는 단계만 더했다. */
    private final class MigratingDeferredCsrfToken implements DeferredCsrfToken {

        private final HttpServletRequest request;
        private final HttpServletResponse response;
        private @Nullable CsrfToken token;
        private boolean generated;

        private MigratingDeferredCsrfToken(HttpServletRequest request, HttpServletResponse response) {
            this.request = request;
            this.response = response;
        }

        @Override
        public CsrfToken get() {
            return init();
        }

        @Override
        public boolean isGenerated() {
            init();
            return generated;
        }

        private CsrfToken init() {
            if (token != null) {
                return token;
            }
            CsrfToken loaded = loadToken(request);
            if (loaded != null) {
                token = loaded;
                return loaded;
            }
            String legacy = legacyValue(request);
            if (legacy != null) {
                CsrfToken migrated = new DefaultCsrfToken(HEADER_NAME, PARAMETER_NAME, legacy);
                saveToken(migrated, request, response);
                expireLegacyCookie(response);
                token = migrated;
                return migrated;
            }
            CsrfToken fresh = generateToken(request);
            saveToken(fresh, request, response);
            generated = true;
            token = fresh;
            return fresh;
        }
    }
}
