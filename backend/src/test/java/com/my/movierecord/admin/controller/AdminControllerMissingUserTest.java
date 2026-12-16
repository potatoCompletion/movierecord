package com.my.movierecord.admin.controller;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.auth.service.TokenService;
import com.my.movierecord.auth.service.NewUserSaver;
import com.my.movierecord.auth.service.UserService;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.config.TimeConfig;
import com.my.movierecord.support.SecurityTestConfig;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 회원 처리 경로에 숫자 형식은 맞지만 없는 회원 id 가 오면 500 이 아니라 회원 목록으로 돌아가는지, 있는 회원은 상태별로
 * 지금처럼 처리되는지 확인한다. 컨트롤러와 {@link UserService}의 맞물림을 보려고 서비스는 실제 빈을 올리고 저장소만 목으로 둔다
 * (목 저장소의 {@code findById}는 기본으로 {@code Optional.empty()}를 돌려준다).
 */
@WebMvcTest(AdminController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class, UserService.class, NewUserSaver.class, TimeConfig.class})
@ActiveProfiles("test")
class AdminControllerMissingUserTest {

    private static final long MISSING_ID = 999L;
    private static final long TARGET_ID = 5L;
    private static final String USER_NOT_FOUND_MESSAGE = "대상 회원을 찾을 수 없습니다.";
    private static final String SELF_WITHDRAW_MESSAGE = "본인 계정은 탈퇴 처리할 수 없습니다.";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    PasswordEncoder passwordEncoder;

    @MockitoBean
    TokenService tokenService;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    @Test
    void 없는_회원_탈퇴_요청은_회원_목록으로_리다이렉트하고_error_flash() throws Exception {
        mockMvc.perform(post("/admin/members/" + MISSING_ID + "/withdraw")
                        .with(csrf())
                        .with(user(admin())))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/members"))
                .andExpect(flash().attribute("error", USER_NOT_FOUND_MESSAGE))
                .andExpect(flash().attributeCount(1));

        then(tokenService).should(never()).revokeAllForUser(anyLong());
    }

    @ParameterizedTest
    @ValueSource(strings = {"approve", "restore"})
    void 없는_회원_승인_복구_요청은_지금처럼_회원_목록으로_리다이렉트(String action) throws Exception {
        mockMvc.perform(post("/admin/members/" + MISSING_ID + "/" + action)
                        .with(csrf())
                        .with(user(admin())))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/members"))
                .andExpect(flash().attributeCount(0));

        then(tokenService).shouldHaveNoInteractions();
    }

    @ParameterizedTest
    @EnumSource(UserStatus.class)
    void 있는_회원_탈퇴는_상태와_상관없이_탈퇴_처리하고_토큰을_폐기(UserStatus status) throws Exception {
        User target = User.builder().username("member").status(status).build();
        given(userRepository.findById(TARGET_ID)).willReturn(Optional.of(target));

        mockMvc.perform(post("/admin/members/" + TARGET_ID + "/withdraw")
                        .with(csrf())
                        .with(user(admin())))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/members"))
                .andExpect(flash().attributeCount(0));

        assertThat(target.getStatus()).isEqualTo(UserStatus.WITHDRAWN);
        then(tokenService).should().revokeAllForUser(TARGET_ID);
    }

    @Test
    void 본인_탈퇴_시도는_지금처럼_거부하고_상태를_바꾸지_않는다() throws Exception {
        User self = User.builder().username("admin").status(UserStatus.ACTIVE).role("ROLE_ADMIN").build();
        given(userRepository.findById(TARGET_ID)).willReturn(Optional.of(self));

        mockMvc.perform(post("/admin/members/" + TARGET_ID + "/withdraw")
                        .with(csrf())
                        .with(user(admin())))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/members"))
                .andExpect(flash().attribute("error", SELF_WITHDRAW_MESSAGE));

        assertThat(self.getStatus()).isEqualTo(UserStatus.ACTIVE);
        then(tokenService).should(never()).revokeAllForUser(anyLong());
    }

    /** 레이아웃 프래그먼트가 principal.displayNickname 을 읽으므로 실제 principal 타입을 쓴다. */
    private static CustomUserPrincipal admin() {
        return new CustomUserPrincipal("admin", "password", "관리자", "ROLE_ADMIN");
    }
}
