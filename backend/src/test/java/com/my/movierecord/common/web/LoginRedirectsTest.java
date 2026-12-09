package com.my.movierecord.common.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class LoginRedirectsTest {

    @Test
    void GET_화면은_경로와_쿼리를_next_로_붙인다() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/records");
        request.setQueryString("filter=mine");

        assertThat(LoginRedirects.loginUrlReturningTo(request)).isEqualTo("/auth/login?next=%2Frecords%3Ffilter%3Dmine");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/login", "/login/", "/login/oauth2/code/google", "/auth/login", "/auth/signup", "/auth/logout",
            "/auth"})
    void 홈과_로그인_화면_자신은_next_로_넣지_않는다(String path) {
        assertThat(LoginRedirects.loginUrlReturningTo(new MockHttpServletRequest("GET", path))).isEqualTo("/auth/login");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/error", "/error/", "/error/404"})
    void 오류_화면은_next_로_넣지_않는다(String path) {
        assertThat(LoginRedirects.loginUrlReturningTo(new MockHttpServletRequest("GET", path))).isEqualTo("/auth/login");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/errors", "/error-log", "/authors", "/logins"})
    void 접두사만_같은_다른_경로는_next_로_넣는다(String path) {
        assertThat(LoginRedirects.loginUrlReturningTo(new MockHttpServletRequest("GET", path)))
                .isEqualTo("/auth/login?next=%2F" + path.substring(1));
    }

    @Test
    void GET_이_아니면_next_없이() {
        assertThat(LoginRedirects.loginUrlReturningTo(new MockHttpServletRequest("POST", "/records")))
                .isEqualTo("/auth/login");
    }

    @ParameterizedTest
    @ValueSource(strings = {"//evil.example/x", "/.//evil.example", "/%2e%2e//evil.example"})
    void 같은_오리진_경로가_아니면_next_없이(String path) {
        assertThat(LoginRedirects.loginUrlReturningTo(new MockHttpServletRequest("GET", path))).isEqualTo("/auth/login");
    }
}
