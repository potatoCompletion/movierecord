package com.my.movierecord.common.api;

import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.kobis.service.KobisService;
import com.my.movierecord.record.exception.RecordAccessDeniedException;
import com.my.movierecord.support.SecurityTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code @ApiController}가 던진 접근 거부가 500 이 아니라 403 {@code FORBIDDEN}(남의 감상 기록은 {@code RECORD_FORBIDDEN})
 * Problem 으로 나가는지, 실제 보안 설정에서 본다. {@code FORBIDDEN} 본문은 보안 필터 단계의 거부({@code ApiAccessDeniedHandler})와 같은 형식·코드·문구여야 하고, 필터 단계의 응답
 * (미인증 401, CSRF 실패 403 {@code CSRF_INVALID})은 그대로여야 한다.
 */
@WebMvcTest(ApiAccessDeniedWebMvcTest.DenyingApiController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class, ApiAccessDeniedWebMvcTest.DenyingApiController.class})
@ActiveProfiles("test")
class ApiAccessDeniedWebMvcTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    KobisService kobisService;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    @Test
    void 컨트롤러의_접근_거부는_403_FORBIDDEN_Problem() throws Exception {
        mockMvc.perform(get("/api/test-denied/plain").with(user(principal())))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.detail").value("접근 권한이 없습니다."))
                .andExpect(jsonPath("$.instance").value("/api/test-denied/plain"));
    }

    @Test
    void 남의_감상_기록_거부는_403_RECORD_FORBIDDEN_Problem() throws Exception {
        mockMvc.perform(get("/api/test-denied/record").with(user(principal())))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("RECORD_FORBIDDEN"))
                .andExpect(jsonPath("$.detail").value("본인의 감상평만 수정하거나 삭제할 수 있습니다."));
    }

    @Test
    void 필터_단계_CSRF_실패는_그대로_CSRF_INVALID() throws Exception {
        mockMvc.perform(post("/api/test-denied/record").with(user(principal())))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    @Test
    void 필터_단계_미인증은_그대로_401() throws Exception {
        mockMvc.perform(get("/api/test-denied/record"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void CSRF가_있으면_컨트롤러까지_가서_RECORD_FORBIDDEN() throws Exception {
        mockMvc.perform(post("/api/test-denied/record").with(csrf()).with(user(principal())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("RECORD_FORBIDDEN"));
    }

    private static CustomUserPrincipal principal() {
        return new CustomUserPrincipal("user", "password", "테스트유저", "ROLE_USER");
    }

    @ApiController
    static class DenyingApiController {

        @GetMapping("/api/test-denied/record")
        String record() {
            throw new RecordAccessDeniedException(1L);
        }

        @PostMapping("/api/test-denied/record")
        String recordPost() {
            throw new RecordAccessDeniedException(1L);
        }

        @GetMapping("/api/test-denied/plain")
        String plain() {
            throw new AccessDeniedException("denied");
        }
    }
}
