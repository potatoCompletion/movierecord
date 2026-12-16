package com.my.movierecord.admin.controller;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.auth.service.TokenService;
import com.my.movierecord.auth.service.UserService;
import com.my.movierecord.common.web.CookieFlashMapManager;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.support.SecurityTestConfig;
import jakarta.servlet.http.Cookie;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 회원 관리 화면의 flash 메시지가 공통 레이아웃(fragments/layout :: flash)이 읽는 키로 전달되는지 확인한다.
 */
@WebMvcTest(AdminController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class})
@ActiveProfiles("test")
class AdminControllerTest {

    private static final String SELF_WITHDRAW_MESSAGE = "본인 계정은 탈퇴 처리할 수 없습니다.";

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

    @Test
    void 본인_탈퇴_시도는_레이아웃이_읽는_error_키로_flash() throws Exception {
        given(userService.findById(1L)).willReturn(Optional.of(User.builder().username("admin").build()));

        mockMvc.perform(post("/admin/members/1/withdraw")
                        .with(csrf())
                        .with(user(admin())))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/members"))
                .andExpect(flash().attribute("error", SELF_WITHDRAW_MESSAGE))
                .andExpect(flash().attributeCount(1));

        then(userService).should().findById(1L);
        then(userService).shouldHaveNoMoreInteractions();
        then(tokenService).should(never()).revokeAllForUser(anyLong());
    }

    @Test
    void 본인_탈퇴_시도_후_리다이렉트된_회원_목록에_오류_메시지가_표시된다() throws Exception {
        given(userService.findById(1L)).willReturn(Optional.of(User.builder().username("admin").build()));
        given(userService.findAllUsers()).willReturn(List.of());
        given(userService.findWithdrawnUsers()).willReturn(List.of());

        // flash 는 세션이 아니라 FLASH 쿠키로 전달되므로, POST 응답의 쿠키를 그대로 다음 GET 에 싣는다.
        Cookie flashCookie = mockMvc.perform(post("/admin/members/1/withdraw")
                        .with(csrf())
                        .with(user(admin())))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getCookie(CookieFlashMapManager.COOKIE_NAME);
        assertThat(flashCookie).isNotNull();

        mockMvc.perform(get("/admin/members")
                        .cookie(flashCookie)
                        .with(user(admin())))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("class=\"flash-message error\"")
                        .contains(SELF_WITHDRAW_MESSAGE));
    }

    @Test
    void 회원_목록은_저장된_닉네임을_그대로_보인다() throws Exception {
        User member = User.builder().username("alice").name("앨리스").nickname("alice").status(UserStatus.ACTIVE).build();
        ReflectionTestUtils.setField(member, "id", 2L);
        ReflectionTestUtils.setField(member, "createdAt", LocalDateTime.of(2026, 12, 9, 21, 30));
        given(userService.findAllUsers()).willReturn(List.of(member));
        given(userService.findWithdrawnUsers()).willReturn(List.of());

        mockMvc.perform(get("/admin/members").with(user(admin())))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("title=\"alice\"").doesNotContain("관객"));
    }

    /** 레이아웃 프래그먼트가 principal.displayNickname 을 읽으므로 실제 principal 타입을 쓴다. */
    private static CustomUserPrincipal admin() {
        return new CustomUserPrincipal("admin", "password", "관리자", "ROLE_ADMIN");
    }
}
