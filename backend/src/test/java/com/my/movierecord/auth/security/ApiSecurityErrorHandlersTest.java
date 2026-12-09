package com.my.movierecord.auth.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.web.csrf.MissingCsrfTokenException;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code /api/**}와 서버 렌더링 경로의 미인증·접근 거부 응답이 갈리는지 검증한다. 필터 체인 연결은
 * {@code AuthApiContractTest}, {@code AuthApiIntegrationTest}가 본다.
 */
class ApiSecurityErrorHandlersTest {

    private static final RequestMatcher API = PathPatternRequestMatcher.withDefaults().matcher("/api/**");

    private final JsonMapper objectMapper = JsonMapper.builder().build();
    private final RestAuthenticationEntryPoint entryPoint = new RestAuthenticationEntryPoint(objectMapper, API);
    private final ApiAccessDeniedHandler deniedHandler = new ApiAccessDeniedHandler(objectMapper, API);

    @Test
    void API_미인증은_Accept와_관계없이_401_Problem() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/me");
        request.addHeader("Accept", "text/html");
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(request, response, new InsufficientAuthenticationException("x"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(response.getRedirectedUrl()).isNull();
        assertThat(response.getContentAsString()).contains("\"code\":\"UNAUTHENTICATED\"", "\"instance\":\"/api/me\"");
    }

    @Test
    void 화면_경로_미인증은_로그인_페이지로_리다이렉트() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/my-page");
        request.addHeader("Accept", "text/html");
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(request, response, new InsufficientAuthenticationException("x"));

        assertThat(response.getRedirectedUrl()).isEqualTo("/auth/login?next=%2Fmy-page");
    }

    @Test
    void 화면_경로_리다이렉트는_쿼리까지_next로_넘긴다() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/records/new");
        request.setQueryString("tmdbId=27205&type=movie");

        assertThat(redirectOf(request)).isEqualTo("/auth/login?next=%2Frecords%2Fnew%3FtmdbId%3D27205%26type%3Dmovie");
    }

    @Test
    void GET_이_아니거나_홈이면_next_없이_로그인_화면으로() throws Exception {
        assertThat(redirectOf(new MockHttpServletRequest("POST", "/records"))).isEqualTo("/auth/login");
        assertThat(redirectOf(new MockHttpServletRequest("GET", "/"))).isEqualTo("/auth/login");
    }

    /** 다른 호스트로 해석될 수 있는 경로(//host, /\host)는 next 로 넘기지 않는다(open redirect 방지). */
    @Test
    void 같은_오리진_경로가_아니면_next를_붙이지_않는다() throws Exception {
        assertThat(redirectOf(new MockHttpServletRequest("GET", "//evil.example/x"))).isEqualTo("/auth/login");
        assertThat(redirectOf(new MockHttpServletRequest("GET", "/\\evil.example/x"))).isEqualTo("/auth/login");
        MockHttpServletRequest withSpace = new MockHttpServletRequest("GET", "/records");
        withSpace.setQueryString("q=a b");
        assertThat(redirectOf(withSpace)).isEqualTo("/auth/login");
    }

    private String redirectOf(MockHttpServletRequest request) throws Exception {
        request.addHeader("Accept", "text/html");
        MockHttpServletResponse response = new MockHttpServletResponse();
        entryPoint.commence(request, response, new InsufficientAuthenticationException("x"));
        return response.getRedirectedUrl();
    }

    @Test
    void 화면_경로라도_JSON만_받는_요청은_기존_JSON_401() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/records/new");
        request.addHeader("Accept", "application/json");
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(request, response, new InsufficientAuthenticationException("x"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        assertThat(response.getContentAsString()).contains("\"message\"").doesNotContain("\"code\"");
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

    @Test
    void 화면_경로의_접근_거부는_기존_기본_처리() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        deniedHandler.handle(new MockHttpServletRequest("POST", "/auth/logout"), response,
                new MissingCsrfTokenException(null));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).isNull();
        assertThat(response.getContentAsString()).isEmpty();
    }
}
