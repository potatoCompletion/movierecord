package com.my.movierecord.auth.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.web.csrf.MissingCsrfTokenException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 미인증·접근 거부 응답이 경로·{@code Accept}와 관계없이 {@code Problem} JSON 인지 검증한다. 필터 체인 연결은
 * {@code AuthApiContractTest}, {@code AuthApiIntegrationTest}가 본다.
 */
class ApiSecurityErrorHandlersTest {

    private final JsonMapper objectMapper = JsonMapper.builder().build();
    private final RestAuthenticationEntryPoint entryPoint = new RestAuthenticationEntryPoint(objectMapper);
    private final ApiAccessDeniedHandler deniedHandler = new ApiAccessDeniedHandler(objectMapper);

    /** 화면은 SPA 라 HTML 을 원하는 요청도 로그인 화면으로 리다이렉트하지 않는다. */
    @ParameterizedTest
    @ValueSource(strings = {"text/html", "application/json", "*/*"})
    void 미인증은_Accept와_관계없이_401_Problem이고_리다이렉트하지_않는다(String accept) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/me");
        request.addHeader("Accept", accept);
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(request, response, new InsufficientAuthenticationException("x"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(response.getRedirectedUrl()).isNull();
        assertThat(response.getContentAsString()).contains("\"code\":\"UNAUTHENTICATED\"", "\"instance\":\"/api/me\"");
    }

    /** 예전 서버 렌더링 화면 경로도 같다(예전에는 로그인 화면으로 리다이렉트했다). */
    @Test
    void API_밖의_미인증도_401_Problem() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/my-page");
        request.addHeader("Accept", "text/html");
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(request, response, new InsufficientAuthenticationException("x"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getRedirectedUrl()).isNull();
        assertThat(response.getContentAsString()).contains("\"code\":\"UNAUTHENTICATED\"");
    }

    @Test
    void API_CSRF_실패는_403_CSRF_INVALID_그_밖의_거부는_FORBIDDEN() throws Exception {
        MockHttpServletResponse csrf = new MockHttpServletResponse();
        deniedHandler.handle(new MockHttpServletRequest("POST", "/api/auth/login"), csrf,
                new MissingCsrfTokenException(null));
        MockHttpServletResponse forbidden = new MockHttpServletResponse();
        deniedHandler.handle(new MockHttpServletRequest("GET", "/api/admin/members"), forbidden,
                new AccessDeniedException("x"));

        assertThat(csrf.getStatus()).isEqualTo(403);
        assertThat(csrf.getContentAsString()).contains("\"code\":\"CSRF_INVALID\"");
        assertThat(forbidden.getStatus()).isEqualTo(403);
        assertThat(forbidden.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(forbidden.getContentAsString()).contains("\"code\":\"FORBIDDEN\"");
    }

    /** 로그아웃 대체 경로의 CSRF 실패도 CSRF_INVALID 라 SPA 가 토큰을 다시 받아 한 번 더 보낸다(http.ts sendWithCsrfRetry). */
    @Test
    void 로그아웃_대체_경로의_CSRF_실패도_403_CSRF_INVALID_Problem() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        deniedHandler.handle(new MockHttpServletRequest("POST", "/auth/logout"), response,
                new MissingCsrfTokenException(null));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(response.getContentAsString()).contains("\"code\":\"CSRF_INVALID\"", "\"instance\":\"/auth/logout\"");
    }
}
