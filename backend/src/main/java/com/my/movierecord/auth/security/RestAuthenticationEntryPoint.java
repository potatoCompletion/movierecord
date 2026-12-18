package com.my.movierecord.auth.security;

import com.my.movierecord.common.api.ApiErrorCode;
import com.my.movierecord.common.api.ApiProblems;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * 미인증 접근 처리. 항상 401 {@code Problem}({@code code=UNAUTHENTICATED})이고, {@code Accept}와 관계없이 리다이렉트하지 않는다.
 *
 * <p>로그인이 필요한 경로는 {@code /api/**}뿐이다(화면은 SPA 이고, 로그인 화면으로 보내는 일은 SPA 가 한다).
 */
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ObjectMapper objectMapper;

    public RestAuthenticationEntryPoint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        ApiProblems.write(request, response, objectMapper, HttpStatus.UNAUTHORIZED, ApiErrorCode.UNAUTHENTICATED,
                "로그인이 필요합니다.");
    }
}
