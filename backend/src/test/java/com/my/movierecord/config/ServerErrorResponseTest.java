package com.my.movierecord.config;

import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.security.JwtProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 서블릿 컨테이너(임의 포트)에서 Spring 이 내는 오류가 화면이 아닌지 본다: Whitelabel 오류 페이지가 아니고, 본문에 예외·스택
 * 정보가 없다. MockMvc 는 컨테이너의 오류 디스패치({@code /error})를 하지 않으므로 필터 단계의 오류는 여기서만 볼 수 있다.
 * 화면이 없어진 뒤에도 남아야 하는 경로(OAuth2 시작, 로그아웃 대체 경로)도 같은 왕복으로 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ServerErrorResponseTest {

    private static final List<String> LEAKS = List.of("Whitelabel", "Exception", "exception", "trace", "at com.",
            "at org.", "<html");

    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    @LocalServerPort
    int port;

    @Autowired
    JwtProvider jwtProvider;

    /**
     * API 밖의 처리기 없는 경로는 로그인 여부와 관계없이 404 다(nginx 가 Spring 의 404 만 SPA 404 화면으로 바꾼다).
     * 예전에는 비로그인이면 로그인 화면으로 302 였다. API 의 인가는 그대로다: 비로그인 401, 관리자 API 는 일반 사용자 403.
     */
    @ParameterizedTest(name = "{0} {1} → {2} {3}")
    @CsvSource({
            "anonymous, /foo,               404, NOT_FOUND",
            "user,      /foo,               404, NOT_FOUND",
            "admin,     /foo,               404, NOT_FOUND",
            "anonymous, /api/no-such-api,   401, UNAUTHENTICATED",
            "user,      /api/no-such-api,   404, NOT_FOUND",
            "anonymous, /api/admin/users,   401, UNAUTHENTICATED",
            "user,      /api/admin/users,   403, FORBIDDEN",
            "anonymous, /api/me,            401, UNAUTHENTICATED"})
    void 로그인_여부별_응답(String who, String path, int status, String code) throws Exception {
        HttpRequest.Builder request = get(path).header(HttpHeaders.ACCEPT, MediaType.TEXT_HTML_VALUE);
        if (!"anonymous".equals(who)) {
            String role = "admin".equals(who) ? "ROLE_ADMIN" : "ROLE_USER";
            String token = jwtProvider.createAccessToken("se_" + who, 9_000L, role, who, null);
            request.header(HttpHeaders.COOKIE, CookieUtil.ACCESS_TOKEN + "=" + token);
        }

        HttpResponse<String> response = send(request);

        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue(HttpHeaders.LOCATION)).isEmpty();
        assertProblem(response, code);
    }

    /** 컨테이너 헬스체크가 쓰는 readiness 그룹(운영에서는 관리 포트). 테스트 프로필은 같은 포트로 연다. */
    @Test
    void 헬스체크_readiness는_인증_없이_열린다() throws Exception {
        HttpResponse<String> response = send(get("/actuator/health/readiness"));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }

    /** 예전 서버 렌더링 화면·정적 파일 경로. 404 는 nginx 가 SPA 404 화면으로 바꾼다. */
    @ParameterizedTest
    @ValueSource(strings = {"/", "/movie/550", "/records", "/my-page", "/admin/members", "/search?q=a",
            "/css/style.css", "/js/logout.js", "/images/tmdb-logo.svg", "/no-such-page"})
    void API_밖의_없는_경로는_HTML을_원해도_404_Problem이고_예외_정보가_없다(String path) throws Exception {
        HttpResponse<String> response = send(get(path).header(HttpHeaders.ACCEPT, MediaType.TEXT_HTML_VALUE));

        assertThat(response.statusCode()).isEqualTo(404);
        assertProblem(response, "NOT_FOUND");
    }

    /** 예전 화면의 폼 POST(배포 전에 열어 둔 화면)도 처리하지 않는다. CSRF 를 통과해도 404 다. */
    @ParameterizedTest
    @ValueSource(strings = {"/records/1/delete", "/admin/members/1/approve", "/my-page/profile"})
    void 예전_화면의_폼_POST는_404(String path) throws Exception {
        String xsrf = xsrfCookie();
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri(path))
                .header(HttpHeaders.COOKIE, "XSRF-TOKEN=" + xsrf)
                .header("X-XSRF-TOKEN", xsrf)
                .POST(HttpRequest.BodyPublishers.noBody()));

        assertThat(response.statusCode()).isEqualTo(404);
        assertProblem(response, "NOT_FOUND");
    }

    /** 필터 단계의 오류(모르는 소셜 로그인 제공자)는 컨테이너가 /error 로 넘긴다. 그래도 화면·예외 메시지가 아니다. */
    @Test
    void 필터_단계의_오류도_HTML_오류_화면이_아니라_Problem이다() throws Exception {
        HttpResponse<String> response = send(get("/oauth2/authorization/no-such-provider")
                .header(HttpHeaders.ACCEPT, MediaType.TEXT_HTML_VALUE));

        assertThat(response.statusCode()).isEqualTo(500);
        assertProblem(response, "INTERNAL_ERROR");
        assertThat(response.body()).contains("\"instance\":\"/oauth2/authorization/no-such-provider\"")
                .doesNotContain("Client Registration", "no-such-provider\"}");
    }

    @Test
    void OAuth2_시작은_제공자로_리다이렉트하고_세션을_만들지_않는다() throws Exception {
        HttpResponse<String> response = send(get("/oauth2/authorization/google"));

        assertThat(response.statusCode()).isEqualTo(302);
        assertThat(response.headers().firstValue(HttpHeaders.LOCATION)).hasValueSatisfying(
                location -> assertThat(location).startsWith("https://accounts.google.com/"));
        assertThat(response.headers().allValues(HttpHeaders.SET_COOKIE)).noneMatch(c -> c.startsWith("JSESSIONID="));
    }

    @Test
    void 로그아웃_대체_경로는_쿠키를_지우고_홈으로_리다이렉트한다() throws Exception {
        String xsrf = xsrfCookie();
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/auth/logout"))
                .header(HttpHeaders.COOKIE, "XSRF-TOKEN=" + xsrf)
                .header("X-XSRF-TOKEN", xsrf)
                .POST(HttpRequest.BodyPublishers.noBody()));

        assertThat(response.statusCode()).isEqualTo(302);
        assertThat(response.headers().firstValue(HttpHeaders.LOCATION)).hasValueSatisfying(
                location -> assertThat(URI.create(location).getPath()).isEqualTo("/"));
        assertThat(response.headers().allValues(HttpHeaders.SET_COOKIE))
                .anyMatch(c -> c.startsWith(CookieUtil.ACCESS_TOKEN + "=") && c.contains("Max-Age=0"));
    }

    /** 예전 서버 렌더링 화면 JS 가 쓰던 검색 JSON 은 없다. 공개였던 자동완성도 이제 다른 API 처럼 로그인이 필요하다. */
    @ParameterizedTest
    @ValueSource(strings = {"/api/tmdb/search?query=a", "/api/tmdb/search/unified?query=a"})
    void 예전_TMDB_검색_JSON은_공개가_아니다(String path) throws Exception {
        HttpResponse<String> response = send(get(path));

        assertThat(response.statusCode()).isEqualTo(401);
        assertProblem(response, "UNAUTHENTICATED");
    }

    @Test
    void API_응답은_저장하지_않는다() throws Exception {
        HttpResponse<String> response = send(get("/api/me"));

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue(HttpHeaders.CACHE_CONTROL)).hasValueSatisfying(
                value -> assertThat(value).contains("no-store"));
    }

    private static void assertProblem(HttpResponse<String> response, String code) {
        assertThat(response.headers().firstValue(HttpHeaders.CONTENT_TYPE)).hasValueSatisfying(
                type -> assertThat(type).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE));
        assertThat(response.body()).contains("\"code\":\"" + code + "\"");
        for (String leak : LEAKS) {
            assertThat(response.body()).doesNotContain(leak);
        }
    }

    private String xsrfCookie() throws Exception {
        HttpResponse<String> response = send(get("/api/auth/csrf"));
        assertThat(response.statusCode()).isEqualTo(204);
        return response.headers().allValues(HttpHeaders.SET_COOKIE).stream()
                .filter(c -> c.startsWith("XSRF-TOKEN="))
                .map(c -> c.substring("XSRF-TOKEN=".length(), c.indexOf(';')))
                .findFirst()
                .orElseThrow();
    }

    private HttpRequest.Builder get(String path) {
        return HttpRequest.newBuilder(uri(path)).GET();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
