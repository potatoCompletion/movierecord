package com.my.movierecord.common.web;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * SPA 로그인 화면({@code /auth/login})으로 보내는 주소. 로그인한 뒤 지금 화면으로 돌아오도록 {@code next}를 붙인다.
 *
 * <p>{@code next}는 GET 요청의 경로+쿼리이고, {@link SameOriginPaths}를 지키는 값만 쓴다. 홈({@code /})과 로그인 화면 자신
 * ({@code /auth/*}, 예전 폼 로그인 경로 {@code /login})은 넣지 않는다(돌아가 봐야 같은 화면이거나 없는 화면이다).
 * GET 이 아니면(폼 제출 등) 돌아가도 같은 요청을 다시 보낼 수 없으므로 넣지 않는다. SPA 도 {@code next}를 다시 검사한다.
 */
public final class LoginRedirects {

    public static final String LOGIN_PAGE = "/auth/login";

    private LoginRedirects() {
    }

    /** 로그인 화면 주소. 돌아올 경로가 있으면 {@code ?next=} 를 붙인다. */
    public static String loginUrlReturningTo(HttpServletRequest request) {
        return returnTarget(request)
                .map(target -> LOGIN_PAGE + "?next=" + URLEncoder.encode(target, StandardCharsets.UTF_8))
                .orElse(LOGIN_PAGE);
    }

    static Optional<String> returnTarget(HttpServletRequest request) {
        if (!"GET".equals(request.getMethod())) {
            return Optional.empty();
        }
        String path = request.getRequestURI();
        String query = request.getQueryString();
        String target = query == null ? path : path + "?" + query;
        if (!SameOriginPaths.isSameOriginPath(target) || isLoginOrHome(path)) {
            return Optional.empty();
        }
        return Optional.of(target);
    }

    private static boolean isLoginOrHome(String path) {
        return "/".equals(path) || "/login".equals(path) || path.startsWith("/auth/") || "/auth".equals(path);
    }
}
