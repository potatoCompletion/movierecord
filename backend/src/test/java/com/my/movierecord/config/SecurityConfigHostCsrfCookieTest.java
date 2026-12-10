package com.my.movierecord.config;

import com.my.movierecord.auth.controller.AuthController;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.security.JwtProvider;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.auth.service.TokenService;
import com.my.movierecord.auth.service.UserService;
import com.my.movierecord.support.SecurityTestConfig;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Secure 쿠키를 쓰는 환경({@code app.cookie.secure=true}, 운영)의 CSRF 쿠키. 쿠키 이름 전환 2단계(docs/auth.md 3장):
 * 쿠키는 {@code __Host-XSRF-TOKEN}이고, 예전 {@code XSRF-TOKEN} 쿠키는 지우기만 하며 그 값은 받지 않는다.
 *
 * <p>XSRF 쿠키 발급을 단언하므로 {@code csrf()} 후처리기를 쓰지 않고 새 컨텍스트에서 시작한다(docs/testing.md).
 * 로컬 http({@code app.cookie.secure=false})는 {@link SecurityConfigCsrfCookieTest}가 본다.
 */
@WebMvcTest(value = AuthController.class, properties = "app.cookie.secure=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@Import({SecurityConfig.class, PasswordEncoderConfig.class, SecurityTestConfig.class})
@ActiveProfiles("test")
class SecurityConfigHostCsrfCookieTest {

    private static final String COOKIE = "__Host-XSRF-TOKEN";
    private static final String LEGACY = "XSRF-TOKEN";
    private static final String HEADER = "X-XSRF-TOKEN";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JwtProvider jwtProvider;

    @MockitoBean
    UserService userService;

    @MockitoBean
    TokenService tokenService;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    @Test
    void 쿠키가_없으면_Host_접두사_쿠키를_Secure_Path_루트_Domain_없이_발급한다() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/csrf")).andReturn();

        assertThat(setCookies(result))
                .anyMatch(c -> c.startsWith(COOKIE + "=") && !c.startsWith(COOKIE + "=;")
                        && c.contains("Path=/;") && c.contains("Secure")
                        && !c.contains("Domain") && !c.contains("HttpOnly"))
                .noneMatch(c -> c.startsWith(LEGACY + "="));
    }

    @Test
    void 예전_이름_쿠키가_있으면_만료시키고_그_값은_쓰지_않고_새_토큰을_발급한다() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/csrf").cookie(new Cookie(LEGACY, "legacy-tok")))
                .andReturn();

        List<String> setCookies = setCookies(result);
        assertThat(setCookies)
                .as("예전 쿠키를 Path=/ 로 만료시킨다")
                .anyMatch(c -> c.startsWith(LEGACY + "=;") && c.contains("Path=/") && c.contains("Max-Age=0"))
                .as("새 이름 쿠키는 서버가 새로 만든 값이다(예전 값을 옮기지 않는다)")
                .anyMatch(c -> c.startsWith(COOKIE + "=") && !c.startsWith(COOKIE + "=;"))
                .noneMatch(c -> c.startsWith(COOKIE + "=legacy-tok"));
    }

    @Test
    void 새_이름_쿠키만_있으면_아무_CSRF_쿠키도_다시_설정하지_않는다() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/csrf").cookie(new Cookie(COOKIE, "current")))
                .andReturn();

        assertThat(setCookies(result))
                .noneMatch(c -> c.startsWith(COOKIE + "="))
                .noneMatch(c -> c.startsWith(LEGACY + "="));
    }

    /** 2단계 회귀: NullAuthenticatedSessionStrategy 가 새 이름 쿠키에도 그대로 적용되는지. */
    @Test
    void JWT_인증_요청은_기존_Host_쿠키를_삭제하거나_교체하지_않는다() throws Exception {
        String access = jwtProvider.createAccessToken("admin", 1L, "ROLE_ADMIN", "관리자", null);

        MvcResult result = mockMvc.perform(get("/api/anything")
                        .cookie(new Cookie(CookieUtil.ACCESS_TOKEN, access), new Cookie(COOKIE, "current")))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isNotEqualTo(401);
        assertThat(setCookies(result)).noneMatch(c -> c.startsWith(COOKIE + "="));
    }

    @Test
    void 새_이름_쿠키와_같은_헤더로_보낸_상태_변경_요청은_통과한다() throws Exception {
        mockMvc.perform(post("/auth/logout")
                        .cookie(new Cookie(COOKIE, "tok"))
                        .header(HEADER, "tok"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void 새_이름_쿠키와_다른_헤더_값은_거절한다() throws Exception {
        mockMvc.perform(post("/auth/logout")
                        .cookie(new Cookie(COOKIE, "tok"))
                        .header(HEADER, "other"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 예전_이름_쿠키와_그_값의_헤더로_보낸_API_요청은_CSRF_INVALID로_거절하고_쿠키를_바꿔_준다() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/logout")
                        .cookie(new Cookie(LEGACY, "legacy-tok"))
                        .header(HEADER, "legacy-tok"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"))
                .andReturn();

        // 같은 403 응답에서 예전 쿠키를 지우고 새 이름 쿠키를 준다. SPA 는 이 쿠키로 한 번 다시 보낸다.
        assertThat(setCookies(result))
                .anyMatch(c -> c.startsWith(LEGACY + "=;") && c.contains("Max-Age=0"))
                .anyMatch(c -> c.startsWith(COOKIE + "=") && !c.startsWith(COOKIE + "=;"));
    }

    @Test
    void 예전_이름_쿠키와_그_값의_헤더로_보낸_화면_폼_요청도_거절한다() throws Exception {
        String access = jwtProvider.createAccessToken("alice", 1L, "ROLE_USER", "앨리스", null);

        mockMvc.perform(post("/auth/logout")
                        .cookie(new Cookie(LEGACY, "legacy-tok"), new Cookie(CookieUtil.ACCESS_TOKEN, access))
                        .header(HEADER, "legacy-tok"))
                .andExpect(status().isForbidden());
    }

    private static List<String> setCookies(MvcResult result) {
        return result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
    }
}
