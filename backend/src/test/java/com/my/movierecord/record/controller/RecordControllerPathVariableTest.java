package com.my.movierecord.record.controller;

import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.kobis.service.KobisService;
import com.my.movierecord.record.service.WatchRecordService;
import com.my.movierecord.support.SecurityTestConfig;
import com.my.movierecord.support.WatchRecordFixture;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import jakarta.persistence.EntityNotFoundException;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * 감상 기록 화면의 {@code {id}}가 숫자로 읽을 수 없는 값(문자·소수·Long 범위 초과)이면 500 이 아니라 404 화면이다.
 * 실제 {@code SecurityConfig}를 올려 인증·CSRF 검사가 먼저 적용되는 순서가 그대로인지도 확인한다.
 */
@WebMvcTest(RecordController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class, TmdbImageUrlProvider.class})
@ActiveProfiles("test")
class RecordControllerPathVariableTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    WatchRecordService watchRecordService;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    KobisService kobisService;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    @BeforeEach
    void setUp() {
        given(userRepository.findByUsername(any(String.class)))
                .willReturn(Optional.of(WatchRecordFixture.createUser()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "1.5", "99999999999999999999"})
    void 상세_숫자가_아닌_id_는_404_화면(String rawId) throws Exception {
        mockMvc.perform(get("/records/" + rawId))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("필름이 끊겼습니다"));

        verifyNoInteractions(watchRecordService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "1.5", "99999999999999999999"})
    void 수정_화면_숫자가_아닌_id_는_404_화면(String rawId) throws Exception {
        mockMvc.perform(get("/records/" + rawId + "/edit").with(user(principal())))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"));

        verifyNoInteractions(watchRecordService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "1.5", "99999999999999999999"})
    void 수정_저장_숫자가_아닌_id_는_404_화면(String rawId) throws Exception {
        mockMvc.perform(post("/records/" + rawId).with(csrf()).with(user(principal()))
                        .param("title", "제목")
                        .param("rating", "4.5")
                        .param("watchedDate", "2024-01-01"))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"));

        verifyNoInteractions(watchRecordService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "1.5", "99999999999999999999"})
    void 삭제_숫자가_아닌_id_는_404_화면(String rawId) throws Exception {
        mockMvc.perform(post("/records/" + rawId + "/delete").with(csrf()).with(user(principal())))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"));

        verifyNoInteractions(watchRecordService);
    }

    /** 인증·CSRF 는 경로 변수 변환보다 먼저다: 비로그인은 로그인으로, CSRF 토큰이 없으면 403 이다(404 가 아니다). */
    @Test
    void 인증과_CSRF_검사가_변환보다_먼저() throws Exception {
        mockMvc.perform(get("/records/abc/edit"))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(post("/records/abc/delete").with(user(principal())))
                .andExpect(status().isForbidden());

        verifyNoInteractions(watchRecordService);
    }

    /** 숫자이지만 없는 id 는 기존처럼 서비스의 EntityNotFoundException → 404 화면이다. */
    @Test
    void 숫자이지만_없는_id_는_기존처럼_404_화면() throws Exception {
        given(watchRecordService.get(0L)).willThrow(new EntityNotFoundException("not found"));

        mockMvc.perform(get("/records/0"))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"));
    }

    /** 요청 파라미터는 자원 주소가 아니므로 변환 실패는 404 가 아니라 400 이다(종전 500). */
    @Test
    void 숫자형_요청_파라미터_변환_실패는_400() throws Exception {
        mockMvc.perform(get("/records").param("page", "abc").with(user(principal())))
                .andExpect(status().isBadRequest())
                .andExpect(view().name("error/500"));
        mockMvc.perform(get("/records/new").param("tmdbId", "abc").with(user(principal())))
                .andExpect(status().isBadRequest())
                .andExpect(view().name("error/500"));
    }

    private static CustomUserPrincipal principal() {
        return new CustomUserPrincipal("user", "password", "테스트유저", "ROLE_USER");
    }
}
