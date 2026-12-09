package com.my.movierecord.auth.security;

import com.my.movierecord.common.api.ApiErrorCode;
import com.my.movierecord.common.api.ApiProblems;
import com.my.movierecord.common.exception.ApiErrorResponse;
import com.my.movierecord.common.web.SameOriginPaths;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.RequestMatcher;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 미인증 접근 처리.
 *
 * <ul>
 *   <li>{@code /api/**}: 항상 401 {@code Problem}({@code code=UNAUTHENTICATED}). {@code Accept}와 관계없고 리다이렉트하지 않는다.
 *   <li>그 밖에서 JSON만 받는 요청: 401 {@link ApiErrorResponse}(기존 형식).
 *   <li>그 밖(서버 렌더링 화면): SPA 로그인 화면({@code /auth/login})으로 리다이렉트. GET 요청이면 원래 경로를
 *       {@code next}로 넘겨 로그인 후 돌아오게 한다(같은 오리진 경로일 때만. SPA 도 같은 규칙으로 다시 검사한다).
 * </ul>
 */
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    static final String LOGIN_PAGE = "/auth/login";

    private final ObjectMapper objectMapper;
    private final RequestMatcher apiRequests;

    public RestAuthenticationEntryPoint(ObjectMapper objectMapper, RequestMatcher apiRequests) {
        this.objectMapper = objectMapper;
        this.apiRequests = apiRequests;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        if (apiRequests.matches(request)) {
            ApiProblems.write(request, response, objectMapper, HttpStatus.UNAUTHORIZED, ApiErrorCode.UNAUTHENTICATED,
                    "로그인이 필요합니다.");
            return;
        }
        if (acceptsOnlyJson(request)) {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            ApiErrorResponse body = ApiErrorResponse.of(
                    HttpStatus.UNAUTHORIZED, "인증이 필요합니다.", request.getRequestURI());
            response.getWriter().write(objectMapper.writeValueAsString(body));
            return;
        }
        response.sendRedirect(loginRedirect(request));
    }

    /** GET 이 아니면(폼 제출 등) 돌아가도 같은 요청을 다시 보낼 수 없으므로 {@code next} 없이 보낸다. */
    static String loginRedirect(HttpServletRequest request) {
        if (!"GET".equals(request.getMethod())) {
            return LOGIN_PAGE;
        }
        String query = request.getQueryString();
        String target = query == null ? request.getRequestURI() : request.getRequestURI() + "?" + query;
        if (!SameOriginPaths.isSameOriginPath(target) || "/".equals(target)) {
            return LOGIN_PAGE;
        }
        return LOGIN_PAGE + "?next=" + URLEncoder.encode(target, StandardCharsets.UTF_8);
    }

    private static boolean acceptsOnlyJson(HttpServletRequest request) {
        String accept = request.getHeader("Accept");
        return accept != null && accept.contains("application/json") && !accept.contains("text/html");
    }
}
