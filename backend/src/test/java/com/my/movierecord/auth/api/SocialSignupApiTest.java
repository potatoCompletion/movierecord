package com.my.movierecord.auth.api;

import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.handler.OAuth2LoginFailureHandler;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.security.SocialSignupCookie;
import com.my.movierecord.auth.service.SocialLoginResolver;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 소셜 첫 가입 전 과정을 실제 빈과 DB(H2)로 본다: 소셜 로그인 판정 → 실패 핸들러의 서명 쿠키 → 만 14세 확인 API → 저장된 행.
 * 제공자 호출만 빼고(속성 맵을 직접 넘긴다) 나머지는 운영과 같다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SocialSignupApiTest {

    /** 제공자가 이름·이메일까지 준 경우(예: Google scope 에 email, Naver 제공 정보 미해제). */
    private static final Map<String, Object> GOOGLE_CLAIMS = Map.of(
            "sub", "ss-sub-1", "name", "홍길동", "email", "hong@example.com", "picture", "https://example.com/p.png");
    private static final Map<String, Object> NAVER_PROFILE = Map.of("resultcode", "00",
            "response", Map.of("id", "ss-naver-1", "name", "김철수", "email", "kim@example.com", "nickname", "철수"));

    @Autowired
    MockMvc mockMvc;

    @Autowired
    SocialLoginResolver resolver;

    @Autowired
    OAuth2LoginFailureHandler failureHandler;

    @Autowired
    UserRepository userRepository;

    @Autowired
    JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from users");
    }

    @Test
    void 만_14세_확인_전에는_계정이_없고_확인하면_PENDING_계정이_생긴다_이름과_이메일은_저장하지_않는다() throws Exception {
        Cookie pending = firstLogin("google", "sub", GOOGLE_CLAIMS);
        assertThat(count()).as("소셜 로그인만으로는 계정을 만들지 않는다").isZero();

        mockMvc.perform(withCsrf(post("/api/auth/social-signup")).cookie(pending)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ageConfirmed\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"));

        Map<String, Object> row = jdbc.queryForMap("select * from users");
        assertThat(row).containsEntry(key(row, "username"), "google_ss-sub-1")
                .containsEntry(key(row, "provider"), "GOOGLE")
                .containsEntry(key(row, "provider_id"), "ss-sub-1")
                .containsEntry(key(row, "status"), UserStatus.PENDING.name())
                .containsEntry(key(row, "full_name"), null);
        assertThat(String.valueOf(row.get(key(row, "nickname")))).matches("관객_\\d{5}");
        assertThat(row.values()).noneMatch(v -> v != null && String.valueOf(v).matches(".*(홍길동|hong@example\\.com|example\\.com/p).*"));

        // 승인 전에는 다시 소셜 로그인해도 승인 대기다(가입이 이어지지 않는다).
        assertThatThrownBy(() -> resolver.resolve("google", "sub", GOOGLE_CLAIMS))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        ex -> assertThat(ex.getError().getErrorCode()).isEqualTo("account_pending"));
    }

    @Test
    void Naver_첫_가입도_식별자만_저장한다() throws Exception {
        Cookie pending = firstLogin("naver", "response", NAVER_PROFILE);

        mockMvc.perform(withCsrf(post("/api/auth/social-signup")).cookie(pending)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ageConfirmed\":true}"))
                .andExpect(status().isCreated());

        Map<String, Object> row = jdbc.queryForMap("select * from users");
        assertThat(row).containsEntry(key(row, "provider_id"), "ss-naver-1").containsEntry(key(row, "full_name"), null);
        assertThat(row.values()).noneMatch(v -> v != null && String.valueOf(v).matches(".*(김철수|kim@example\\.com|철수).*"));
    }

    @Test
    void 만_14세_확인이_없으면_계정이_생기지_않는다() throws Exception {
        Cookie pending = firstLogin("google", "sub", GOOGLE_CLAIMS);

        for (String body : new String[] {"{}", "{\"ageConfirmed\":false}", "{\"ageConfirmed\":null}"}) {
            mockMvc.perform(withCsrf(post("/api/auth/social-signup")).cookie(pending)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("ageConfirmed"));
        }

        assertThat(count()).isZero();
    }

    @Test
    void 같은_확인을_두_번_보내도_계정은_하나다() throws Exception {
        Cookie pending = firstLogin("google", "sub", GOOGLE_CLAIMS);
        MockHttpServletRequestBuilder request = withCsrf(post("/api/auth/social-signup")).cookie(pending)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ageConfirmed\":true}");

        mockMvc.perform(request).andExpect(status().isCreated());
        mockMvc.perform(request)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SOCIAL_ACCOUNT_EXISTS"));

        assertThat(count()).isEqualTo(1);
    }

    /** 소셜 로그인 판정과 실패 핸들러를 거쳐 브라우저가 받는 SOCIAL_SIGNUP 쿠키를 만든다. */
    private Cookie firstLogin(String registrationId, String nameAttribute, Map<String, Object> attributes) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        try {
            resolver.resolve(registrationId, nameAttribute, attributes);
            throw new AssertionError("처음 로그인한 사용자는 가입 확인이 필요해야 한다");
        } catch (OAuth2AuthenticationException e) {
            failureHandler.onAuthenticationFailure(new MockHttpServletRequest(), response, e);
        }
        assertThat(response.getRedirectedUrl()).isEqualTo("/auth/signup?social");
        Cookie cookie = response.getCookie(SocialSignupCookie.COOKIE_NAME);
        if (cookie == null) {
            String header = response.getHeader("Set-Cookie");
            assertThat(header).startsWith(SocialSignupCookie.COOKIE_NAME + "=");
            cookie = new Cookie(SocialSignupCookie.COOKIE_NAME, header.substring(header.indexOf('=') + 1, header.indexOf(';')));
        }
        return cookie;
    }

    private int count() {
        return jdbc.queryForObject("select count(*) from users", Integer.class);
    }

    private static String key(Map<String, Object> row, String column) {
        return row.keySet().stream().filter(k -> k.equalsIgnoreCase(column)).findFirst().orElseThrow();
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) throws Exception {
        Cookie xsrf = mockMvc.perform(get("/api/auth/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).isNotNull();
        return request.cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue());
    }
}
