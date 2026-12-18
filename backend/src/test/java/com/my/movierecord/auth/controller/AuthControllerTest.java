package com.my.movierecord.auth.controller;

import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.security.JwtProvider;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.auth.service.TokenService;
import com.my.movierecord.auth.service.UserService;
import com.my.movierecord.config.PasswordEncoderConfig;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.support.SecurityTestConfig;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, PasswordEncoderConfig.class, SecurityTestConfig.class})
@ActiveProfiles("test")
class AuthControllerTest {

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

    // ===== 로그인·회원가입 화면은 SPA(nginx)로 옮겼다 =====

    /** Spring 까지 오더라도(로컬 등) 화면이 아니라 404 다. */
    @Test
    void GET_auth_login_signup_은_더이상_Spring_화면이_아니다() throws Exception {
        mockMvc.perform(get("/auth/login")).andExpect(status().isNotFound());
        mockMvc.perform(get("/auth/signup")).andExpect(status().isNotFound());
    }

    @Test
    void 폼_로그인과_폼_회원가입_제출은_더이상_처리하지_않는다() throws Exception {
        mockMvc.perform(post("/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("username", "alice")
                        .param("password", "pass1234"))
                .andExpect(status().isNotFound())
                .andExpect(result -> assertThat(result.getResponse().getHeaders("Set-Cookie"))
                        .noneMatch(c -> c.startsWith(CookieUtil.ACCESS_TOKEN + "=")));
        mockMvc.perform(post("/auth/signup")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("name", "홍길동")
                        .param("username", "newuser")
                        .param("password", "pass1234")
                        .param("passwordConfirm", "pass1234"))
                .andExpect(status().isNotFound());
        then(userService).shouldHaveNoInteractions();
        then(tokenService).shouldHaveNoInteractions();
    }

    // 토큰 재발급은 POST /api/auth/refresh 로 옮겼다(AuthApiContractTest). 옛 경로는 더 이상 없다.
    @Test
    void POST_auth_token_refresh_는_더이상_토큰을_재발급하지_않는다() throws Exception {
        mockMvc.perform(post("/auth/token/refresh")
                        .with(csrf())
                        .cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "old-refresh")))
                .andExpect(result -> assertThat(result.getResponse().getHeaders("Set-Cookie"))
                        .noneMatch(c -> c.startsWith(CookieUtil.ACCESS_TOKEN + "=")
                                || c.startsWith(CookieUtil.REFRESH_TOKEN + "=")));
        then(tokenService).shouldHaveNoInteractions();
    }

    // ===== POST /auth/logout =====
    // SPA 로그아웃의 대체 경로라 남긴다. 뷰 템플릿 엔진이 없어도 redirect: 뷰 이름으로 302 를 준다(아래 redirectedUrl 단언).

    @Test
    void POST_logout_토큰폐기_및_쿠키만료() throws Exception {
        mockMvc.perform(post("/auth/logout")
                        .with(csrf())
                        .cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "some-refresh")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"))
                .andExpect(header().exists("Set-Cookie"))
                .andExpect(result -> {
                    var setCookies = result.getResponse().getHeaders("Set-Cookie");
                    assertThat(setCookies).anyMatch(c -> c.startsWith(CookieUtil.ACCESS_TOKEN + "=")
                            && c.contains("Max-Age=0"));
                    // 새 Path(/api/auth)와 이전 Path(/auth)의 리프레시 쿠키를 모두 지운다.
                    assertThat(setCookies).anyMatch(c -> c.startsWith(CookieUtil.REFRESH_TOKEN + "=")
                            && c.contains("Path=/api/auth") && c.contains("Max-Age=0"));
                    assertThat(setCookies).anyMatch(c -> c.startsWith(CookieUtil.REFRESH_TOKEN + "=")
                            && c.contains("Path=/auth;") && c.contains("Max-Age=0"));
                });

        then(tokenService).should().revoke("some-refresh");
    }

    /** 리프레시 쿠키(Path=/api/auth)는 이 경로로 오지 않는다. 액세스 토큰의 로그인 id 로 그 로그인을 서버에서 끝낸다. */
    @Test
    void POST_logout_액세스_토큰의_로그인_id로_리프레시_토큰을_폐기한다() throws Exception {
        String access = jwtProvider.createAccessToken("alice", 1L, "ROLE_USER", "앨리스", "fam-1");

        mockMvc.perform(post("/auth/logout")
                        .with(csrf())
                        .cookie(new Cookie(CookieUtil.ACCESS_TOKEN, access)))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));

        then(tokenService).should().revokeSession("fam-1", 1L);
    }

    /** 두 폐기는 따로 시도한다. 리프레시 쿠키 쪽 폐기가 실패해도 액세스 토큰의 로그인 id 로 폐기한다. */
    @Test
    void POST_logout_앞의_폐기가_실패해도_로그인_id_폐기는_한다() throws Exception {
        willThrow(new IllegalStateException("db down")).given(tokenService).revoke("some-refresh");
        String access = jwtProvider.createAccessToken("alice", 1L, "ROLE_USER", "앨리스", "fam-1");

        mockMvc.perform(post("/auth/logout")
                        .with(csrf())
                        .cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "some-refresh"),
                                new Cookie(CookieUtil.ACCESS_TOKEN, access)))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));

        then(tokenService).should().revokeSession("fam-1", 1L);
    }

    /** 대체 경로는 마지막 수단이다. 서버 쪽 폐기가 실패해도(DB 장애 등) 쿠키를 지우고 홈으로 보낸다. */
    @Test
    void POST_logout_토큰_폐기가_실패해도_쿠키를_지우고_홈으로() throws Exception {
        willThrow(new IllegalStateException("db down")).given(tokenService).revoke("some-refresh");
        willThrow(new IllegalStateException("db down")).given(tokenService).revokeSession("fam-1", 1L);
        String access = jwtProvider.createAccessToken("alice", 1L, "ROLE_USER", "앨리스", "fam-1");

        mockMvc.perform(post("/auth/logout")
                        .with(csrf())
                        .cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "some-refresh"),
                                new Cookie(CookieUtil.ACCESS_TOKEN, access)))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"))
                .andExpect(result -> assertThat(result.getResponse().getHeaders("Set-Cookie"))
                        .filteredOn(c -> c.contains("Max-Age=0"))
                        .hasSize(3));

        willThrow(new IllegalStateException("db down")).given(tokenService).revoke("other-refresh");
        mockMvc.perform(post("/auth/logout")
                        .with(csrf())
                        .cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "other-refresh")))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getResponse().getHeaders("Set-Cookie"))
                        .filteredOn(c -> c.contains("Max-Age=0"))
                        .hasSize(3));
    }

    @Test
    void POST_logout_리프레시_쿠키가_없어도_쿠키를_지우고_홈으로() throws Exception {
        mockMvc.perform(post("/auth/logout").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"))
                .andExpect(result -> assertThat(result.getResponse().getHeaders("Set-Cookie"))
                        .filteredOn(c -> c.contains("Max-Age=0"))
                        .hasSize(3));
        then(tokenService).shouldHaveNoInteractions();
    }

    /** SPA 가 CSRF_INVALID 를 보고 토큰을 다시 받아 한 번 더 보낸다(http.ts sendWithCsrfRetry). */
    @Test
    void POST_logout_csrf없으면_403_CSRF_INVALID_Problem() throws Exception {
        mockMvc.perform(post("/auth/logout")
                        .cookie(new Cookie(CookieUtil.REFRESH_TOKEN, "some-refresh")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        then(tokenService).shouldHaveNoInteractions();
    }

    /** 로그아웃은 POST 만 받는다. GET 은 405 Problem 이고 쿠키를 지우지 않는다. */
    @Test
    void GET_logout_은_405() throws Exception {
        mockMvc.perform(get("/auth/logout"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(result -> assertThat(result.getResponse().getHeaders("Set-Cookie"))
                        .noneMatch(c -> c.contains("Max-Age=0")));
        then(tokenService).shouldHaveNoInteractions();
    }
}
