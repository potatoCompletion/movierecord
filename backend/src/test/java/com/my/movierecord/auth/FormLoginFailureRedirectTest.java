package com.my.movierecord.auth;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.TokenPair;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.TokenService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 폼 로그인 결과 리다이렉트를 {계정 종류} × {비밀번호 일치 여부} 전 조합으로 검증한다.
 *
 * <p>계정 상태 안내(?disabled, ?withdrawn)는 비밀번호가 맞았을 때만 노출되어야 하고,
 * 그 밖의 실패(없는 아이디, 틀린 비밀번호, 소셜 전용 계정)는 모두 같은 {@code ?error} 로 응답해야 한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FormLoginFailureRedirectTest {

    private static final String PASSWORD = "correct-pass1";
    private static final String WRONG_PASSWORD = "wrong-pass1";
    private static final String OAUTH_SENTINEL = "OAUTH_ACCOUNT_NO_PASSWORD";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    UserRepository userRepository;

    @Autowired
    PasswordEncoder passwordEncoder;

    /** 로그인 성공 핸들러가 Redis 를 건드리지 않도록 토큰 발급만 대체한다. */
    @MockitoBean
    TokenService tokenService;

    private final List<Long> createdUserIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        given(tokenService.issueTokenPair(any())).willReturn(new TokenPair("access", "refresh"));
        save(formUser("fl_active", UserStatus.ACTIVE));
        save(formUser("fl_pending", UserStatus.PENDING));
        save(formUser("fl_withdrawn", UserStatus.WITHDRAWN));
        save(User.builder()
                .username("fl_oauth")
                .password("{noop}" + OAUTH_SENTINEL)
                .name("소셜사용자")
                .status(UserStatus.ACTIVE)
                .role("ROLE_USER")
                .provider("GOOGLE")
                .providerId("fl-g001")
                .build());
    }

    @AfterEach
    void tearDown() {
        userRepository.deleteAllById(createdUserIds);
    }

    @ParameterizedTest(name = "{0} / {1} → {2}")
    @CsvSource({
            // 계정             , 비밀번호                   , 기대 리다이렉트
            "fl_unknown         , " + PASSWORD + "           , /auth/login?error",
            "fl_unknown         , " + WRONG_PASSWORD + "     , /auth/login?error",
            "fl_active          , " + PASSWORD + "           , /records",
            "fl_active          , " + WRONG_PASSWORD + "     , /auth/login?error",
            "fl_pending         , " + PASSWORD + "           , /auth/login?disabled",
            "fl_pending         , " + WRONG_PASSWORD + "     , /auth/login?error",
            "fl_withdrawn       , " + PASSWORD + "           , /auth/login?withdrawn",
            "fl_withdrawn       , " + WRONG_PASSWORD + "     , /auth/login?error",
            "fl_oauth           , " + OAUTH_SENTINEL + "     , /auth/login?error",
            "fl_oauth           , " + WRONG_PASSWORD + "     , /auth/login?error",
    })
    void 폼로그인_결과는_비밀번호_검증_이후에만_계정_상태를_드러낸다(
            String username, String password, String expectedRedirect) throws Exception {
        mockMvc.perform(post("/login")
                        .with(csrf())
                        .param("username", username)
                        .param("password", password))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(expectedRedirect));
    }

    @Test
    void 소셜_로그인_시작_경로는_그대로_동작한다() throws Exception {
        mockMvc.perform(get("/oauth2/authorization/google"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("https://accounts.google.com/**"));
    }

    private User formUser(String username, UserStatus status) {
        return User.builder()
                .username(username)
                .password(passwordEncoder.encode(PASSWORD))
                .name("테스터")
                .status(status)
                .role("ROLE_USER")
                .build();
    }

    private void save(User user) {
        createdUserIds.add(userRepository.save(user).getId());
    }
}
