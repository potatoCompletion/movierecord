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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Secure 쿠키를 쓰는 환경({@code app.cookie.secure=true}, 운영)의 CSRF 쿠키 이름과 전환 동작.
 *
 * <p>XSRF 쿠키 발급을 단언하므로 {@code csrf()} 후처리기를 쓰지 않고 새 컨텍스트에서 시작한다(docs/testing.md).
 */
@WebMvcTest(value = AuthController.class, properties = "app.cookie.secure=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@Import({SecurityConfig.class, PasswordEncoderConfig.class, SecurityTestConfig.class})
@ActiveProfiles("test")
class SecurityConfigHostCsrfCookieTest {

    private static final String COOKIE = "__Host-XSRF-TOKEN";
    private static final String LEGACY = "XSRF-TOKEN";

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
    void 쿠키가_없으면_Host_접두사_쿠키를_Secure_Path_루트로_발급한다() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/anything")).andReturn();

        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .anyMatch(c -> c.startsWith(COOKIE + "=") && !c.startsWith(COOKIE + "=;")
                        && c.contains("Path=/") && c.contains("Secure") && !c.contains("Domain") && !c.contains("HttpOnly"))
                .noneMatch(c -> c.startsWith(LEGACY + "="));
    }

    @Test
    void 새_이름_쿠키와_헤더로_보낸_상태_변경_요청이_통과한다() throws Exception {
        mockMvc.perform(post("/auth/logout")
                        .cookie(new Cookie(COOKIE, "tok"))
                        .header("X-XSRF-TOKEN", "tok"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void 전환_중_예전_이름_쿠키만_가진_요청도_403_없이_통과하고_새_이름으로_옮긴다() throws Exception {
        String access = jwtProvider.createAccessToken("alice", 1L, "ROLE_USER", "앨리스");

        MvcResult result = mockMvc.perform(post("/auth/logout")
                        .cookie(new Cookie(LEGACY, "legacy-tok"), new Cookie(CookieUtil.ACCESS_TOKEN, access))
                        .header("X-XSRF-TOKEN", "legacy-tok"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .anyMatch(c -> c.startsWith(COOKIE + "=legacy-tok"))
                .anyMatch(c -> c.startsWith(LEGACY + "=;") && c.contains("Max-Age=0"));
    }

    @Test
    void 쿠키와_다른_헤더_값은_거절한다() throws Exception {
        mockMvc.perform(post("/auth/logout")
                        .cookie(new Cookie(COOKIE, "tok"))
                        .header("X-XSRF-TOKEN", "other"))
                .andExpect(status().isForbidden());
    }
}
