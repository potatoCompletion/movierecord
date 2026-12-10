package com.my.movierecord.admin.controller;

import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.auth.service.TokenService;
import com.my.movierecord.auth.service.UserService;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.support.SecurityTestConfig;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * 관리자 회원 처리 경로의 {@code {id}}가 숫자로 읽을 수 없는 값이면 500 이 아니라 404 화면이다. 실제 {@code SecurityConfig}를
 * 올려 관리자 권한·CSRF 검사가 변환보다 먼저인 순서가 그대로인지(비관리자·CSRF 없는 요청은 지금처럼 403) 함께 확인한다.
 */
@WebMvcTest(AdminController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class})
@ActiveProfiles("test")
class AdminControllerPathVariableTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    UserService userService;

    @MockitoBean
    TokenService tokenService;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    static Stream<Arguments> actionsAndInvalidIds() {
        return Stream.of("withdraw", "approve", "restore")
                .flatMap(action -> Stream.of("abc", "1.5", "99999999999999999999")
                        .map(rawId -> Arguments.of(action, rawId)));
    }

    @ParameterizedTest
    @MethodSource("actionsAndInvalidIds")
    void 관리자_CSRF_포함_숫자가_아닌_id_는_404_화면(String action, String rawId) throws Exception {
        mockMvc.perform(post("/admin/members/" + rawId + "/" + action)
                        .with(csrf())
                        .with(user(principal("admin", "관리자", "ROLE_ADMIN"))))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"));

        verifyNoInteractions(userService, tokenService);
    }

    @ParameterizedTest
    @MethodSource("actionsAndInvalidIds")
    void 비관리자는_변환_전에_403(String action, String rawId) throws Exception {
        mockMvc.perform(post("/admin/members/" + rawId + "/" + action)
                        .with(csrf())
                        .with(user(principal("demo", "데모", "ROLE_USER"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(userService, tokenService);
    }

    @ParameterizedTest
    @MethodSource("actionsAndInvalidIds")
    void CSRF_없는_관리자_요청은_변환_전에_403(String action, String rawId) throws Exception {
        mockMvc.perform(post("/admin/members/" + rawId + "/" + action)
                        .with(user(principal("admin", "관리자", "ROLE_ADMIN"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(userService, tokenService);
    }

    /** 레이아웃 프래그먼트가 principal.displayNickname 을 읽으므로 실제 principal 타입을 쓴다. */
    private static CustomUserPrincipal principal(String username, String name, String role) {
        return new CustomUserPrincipal(username, "password", name, role);
    }
}
