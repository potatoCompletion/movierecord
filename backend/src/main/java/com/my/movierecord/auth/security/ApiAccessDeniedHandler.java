package com.my.movierecord.auth.security;

import com.my.movierecord.common.api.ApiErrorCode;
import com.my.movierecord.common.api.ApiProblems;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * 접근 거부 처리. 경로와 관계없이 403 {@code Problem}이다. CSRF 실패는 {@code CSRF_INVALID}, 그 밖은 {@code FORBIDDEN}.
 * 로그아웃 대체 경로({@code POST /auth/logout})의 CSRF 실패도 {@code CSRF_INVALID}라 SPA 가 토큰을 다시 받아 한 번 더 보낸다.
 *
 * <p>{@code exceptionHandling().accessDeniedHandler(...)}로 등록하면 {@code CsrfFilter}도 이 핸들러를 쓴다
 * ({@code CsrfConfigurer}가 {@code ExceptionHandlingConfigurer}의 핸들러를 가져간다). {@code AuthApiIntegrationTest}가
 * 이 연결을 고정한다.
 */
public class ApiAccessDeniedHandler implements AccessDeniedHandler {

    private final ObjectMapper objectMapper;

    public ApiAccessDeniedHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        if (accessDeniedException instanceof CsrfException) {
            ApiProblems.write(request, response, objectMapper, HttpStatus.FORBIDDEN, ApiErrorCode.CSRF_INVALID,
                    "보안 토큰이 없거나 만료되었습니다. 다시 시도해주세요.");
            return;
        }
        ApiProblems.write(request, response, objectMapper, HttpStatus.FORBIDDEN, ApiErrorCode.FORBIDDEN,
                "접근 권한이 없습니다.");
    }
}
