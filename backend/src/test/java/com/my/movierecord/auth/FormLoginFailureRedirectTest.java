package com.my.movierecord.auth;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.TokenPair;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.service.TokenService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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

    /** 실패 경로마다 비밀번호 비교(bcrypt)가 정확히 한 번 일어나는지 세기 위해 실제 인코더를 감싼다. */
    @MockitoSpyBean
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
        login(username, password)
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(expectedRedirect));
    }

    /**
     * 응답 시간이 계정 유무·상태를 드러내지 않도록, 모든 실패 경로가 비밀번호 비교를 정확히 한 번 거쳐야 한다.
     * 없는 아이디와 소셜 전용 계정은 {@code UsernameNotFoundException} 경로에서 더미 해시와 비교한다.
     */
    @ParameterizedTest(name = "{0} / {1} → matches 1회")
    @CsvSource({
            "fl_unknown   , " + WRONG_PASSWORD,
            "fl_oauth     , " + OAUTH_SENTINEL,
            "fl_oauth     , " + WRONG_PASSWORD,
            "fl_active    , " + WRONG_PASSWORD,
            "fl_pending   , " + WRONG_PASSWORD,
            "fl_withdrawn , " + WRONG_PASSWORD,
    })
    void 모든_실패_경로는_비밀번호_비교를_한번_거친다(String username, String password) throws Exception {
        // 워밍업: 더미 해시는 첫 "없는 아이디" 요청 때 한 번 만들어지므로(encode), 측정 전에 끝내 둔다.
        login("fl_warmup_unknown", WRONG_PASSWORD).andExpect(redirectedUrl("/auth/login?error"));
        clearInvocations(passwordEncoder);

        login(username, password).andExpect(redirectedUrl("/auth/login?error"));

        then(passwordEncoder).should(times(1)).matches(any(), any());
        then(passwordEncoder).should(never()).encode(any());
    }

    @ParameterizedTest(name = "{0} → {1}, 토큰 미발급")
    @CsvSource({
            "fl_pending   , /auth/login?disabled",
            "fl_withdrawn , /auth/login?withdrawn",
    })
    void 상태_안내_응답은_로그인_성공_처리를_거치지_않는다(String username, String expectedRedirect) throws Exception {
        MvcResult result = login(username, PASSWORD)
                .andExpect(redirectedUrl(expectedRedirect))
                .andReturn();

        then(tokenService).should(never()).issueTokenPair(any());
        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .noneMatch(FormLoginFailureRedirectTest::isTokenCookie);
    }

    /** 위 "토큰 미발급" 검증이 실제로 토큰 쿠키를 잡아낼 수 있는지 확인하는 대조군. */
    @Test
    void ACTIVE_계정_로그인_성공은_토큰을_발급한다() throws Exception {
        MvcResult result = login("fl_active", PASSWORD)
                .andExpect(redirectedUrl("/records"))
                .andReturn();

        then(tokenService).should(times(1)).issueTokenPair(any());
        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .anyMatch(FormLoginFailureRedirectTest::isTokenCookie);
    }

    @Test
    void 소셜_로그인_시작_경로는_그대로_동작한다() throws Exception {
        mockMvc.perform(get("/oauth2/authorization/google"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("https://accounts.google.com/**"));
    }

    private ResultActions login(String username, String password) throws Exception {
        return mockMvc.perform(post("/login")
                .with(csrf())
                .param("username", username)
                .param("password", password));
    }

    private static boolean isTokenCookie(String setCookie) {
        return setCookie.startsWith(CookieUtil.ACCESS_TOKEN + "=") || setCookie.startsWith(CookieUtil.REFRESH_TOKEN + "=");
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
