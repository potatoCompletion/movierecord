package com.my.movierecord.mypage.api;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.security.JwtProvider;
import com.my.movierecord.record.repository.WatchRecordRepository;
import jakarta.servlet.http.Cookie;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 마이페이지 API 테스트의 공통 준비. 전체 컨텍스트와 실제 DB(H2)로 요청부터 저장까지 본다.
 *
 * <p>테스트 트랜잭션을 두지 않는다. 닉네임 UNIQUE 제약 위반은 요청의 트랜잭션이 실제로 커밋될 때 난다. 만든 데이터는 직접 지운다.
 * 로그인은 {@code ACCESS_TOKEN} 쿠키, CSRF 는 SPA 와 같은 방법({@code GET /api/auth/csrf} 쿠키 → 헤더)을 쓴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(MyPageApiTestSupport.ClockConfig.class)
// XSRF-TOKEN 쿠키를 실제로 발급받아 쓰므로, csrf() 후처리기가 저장소를 바꿔 둔 컨텍스트를 이어 받지 않게 새로 시작한다(docs/testing.md).
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
abstract class MyPageApiTestSupport {

    static final String SPEC = Path.of(System.getProperty("openapi.spec", "../api/openapi.yaml"))
            .toAbsolutePath().normalize().toString();

    /** KST 2026-03-01 00:30. UTC 로는 아직 2월이라, 이번 달이 JVM 시간대가 아니라 Clock(Asia/Seoul)을 따르는지 드러난다. */
    private static final Instant NOW = Instant.parse("2026-02-28T15:30:00Z");

    private static final String XSRF_COOKIE = "XSRF-TOKEN";
    private static final String XSRF_HEADER = "X-XSRF-TOKEN";

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneId.of("Asia/Seoul"));
        }
    }

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JwtProvider jwtProvider;

    @MockitoSpyBean
    UserRepository userRepository;

    @Autowired
    WatchRecordRepository watchRecordRepository;

    User me;
    User other;

    @BeforeEach
    void setUpUsers() {
        me = saveUser("mp_me", "영화광", UserStatus.ACTIVE);
        other = saveUser("mp_other", "이미있음", UserStatus.ACTIVE);
    }

    @AfterEach
    void cleanUp() {
        watchRecordRepository.deleteAll();
        userRepository.deleteAll();
    }

    User saveUser(String username, String nickname, UserStatus status) {
        return userRepository.save(User.builder()
                .username(username)
                .password("{noop}unused")
                .name("이름")
                .nickname(nickname)
                .status(status)
                .role("ROLE_USER")
                .build());
    }

    MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        String token = jwtProvider.createAccessToken(user.getUsername(), user.getId(), user.getRole(),
                user.getDisplayNickname(), "test-sid");
        return request.cookie(new Cookie(CookieUtil.ACCESS_TOKEN, token));
    }

    MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) throws Exception {
        Cookie xsrf = mockMvc.perform(get("/api/auth/csrf")).andReturn().getResponse().getCookie(XSRF_COOKIE);
        assertThat(xsrf).as("GET /api/auth/csrf 가 XSRF-TOKEN 쿠키를 줘야 한다").isNotNull();
        return request.cookie(xsrf).header(XSRF_HEADER, xsrf.getValue());
    }
}
