package com.my.movierecord.auth.security;

import com.my.movierecord.common.api.ApiErrorCode;
import com.my.movierecord.common.api.ApiProblems;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.util.matcher.RequestMatcher;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * 접근 거부 처리. {@code /api/**}는 403 {@code Problem}(CSRF 실패는 {@code CSRF_INVALID}, 그 밖은 {@code FORBIDDEN})이고,
 * 서버 렌더링 화면은 지금처럼 Spring Security 기본 처리({@link AccessDeniedHandlerImpl}, 403 오류 페이지)를 받는다.
 *
 * <p>{@code exceptionHandling().accessDeniedHandler(...)}로 등록하면 {@code CsrfFilter}도 이 핸들러를 쓴다
 * ({@code CsrfConfigurer}가 {@code ExceptionHandlingConfigurer}의 핸들러를 가져간다). {@code SecurityConfigApiErrorTest}가
 * 이 연결을 고정한다.
 */
public class ApiAccessDeniedHandler implements AccessDeniedHandler {

    private final ObjectMapper objectMapper;
    private final RequestMatcher apiRequests;
    private final AccessDeniedHandler pageHandler = new AccessDeniedHandlerImpl();

    public ApiAccessDeniedHandler(ObjectMapper objectMapper, RequestMatcher apiRequests) {
        this.objectMapper = objectMapper;
        this.apiRequests = apiRequests;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException, ServletException {
        if (!apiRequests.matches(request)) {
            pageHandler.handle(request, response, accessDeniedException);
            return;
        }
        if (accessDeniedException instanceof CsrfException) {
            ApiProblems.write(request, response, objectMapper, HttpStatus.FORBIDDEN, ApiErrorCode.CSRF_INVALID,
                    "보안 토큰이 없거나 만료되었습니다. 다시 시도해주세요.");
            return;
        }
        ApiProblems.write(request, response, objectMapper, HttpStatus.FORBIDDEN, ApiErrorCode.FORBIDDEN,
                "접근 권한이 없습니다.");
    }
}
