package com.my.movierecord.admin.api;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.RefreshTokenRepository;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.security.JwtProvider;
import com.my.movierecord.auth.service.TokenService;
import jakarta.servlet.http.Cookie;
import java.nio.file.Path;
import java.time.LocalDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 관리자 회원 관리 API 테스트의 공통 준비. 전체 컨텍스트와 실제 DB(H2)로 요청부터 저장까지 본다.
 *
 * <p>테스트 트랜잭션을 두지 않는다. 상태 변경과 토큰 폐기가 함께 커밋되거나 함께 취소되는지 봐야 하기 때문이다. 만든 데이터는 직접
 * 지운다. 로그인은 {@code ACCESS_TOKEN} 쿠키, CSRF 는 SPA 와 같은 방법({@code GET /api/auth/csrf} 쿠키 → 헤더)을 쓴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
// XSRF-TOKEN 쿠키를 실제로 발급받아 쓰므로, csrf() 후처리기가 저장소를 바꿔 둔 컨텍스트를 이어 받지 않게 새로 시작한다(docs/testing.md).
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
abstract class AdminUserApiTestSupport {

    static final String SPEC = Path.of(System.getProperty("openapi.spec", "../api/openapi.yaml"))
            .toAbsolutePath().normalize().toString();

    static final String USERS_URL = "/api/admin/users";

    /** 응답에 나오면 안 되는 값. 저장해 두고 응답 본문에 없는지 본다. */
    static final String STORED_PASSWORD = "{noop}stored-password-marker";
    static final String STORED_PROVIDER_ID = "provider-id-marker";

    private static final String XSRF_COOKIE = "XSRF-TOKEN";
    private static final String XSRF_HEADER = "X-XSRF-TOKEN";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JwtProvider jwtProvider;

    @Autowired
    UserRepository userRepository;

    @Autowired
    RefreshTokenRepository refreshTokenRepository;

    @MockitoSpyBean
    TokenService tokenService;

    @Autowired
    JdbcTemplate jdbcTemplate;

    User admin;

    @BeforeEach
    void setUpAdmin() {
        admin = saveUser("au_admin", UserStatus.ACTIVE, "ROLE_ADMIN", LocalDateTime.of(2026, 1, 1, 9, 0));
    }

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("delete from watch_record_emotion");
        jdbcTemplate.update("delete from watch_record");
        refreshTokenRepository.deleteAll();
        userRepository.deleteAll();
    }

    User saveMember(String username, UserStatus status) {
        return saveUser(username, status, "ROLE_USER", LocalDateTime.of(2026, 2, 1, 9, 0));
    }

    User saveUser(String username, UserStatus status, String role, LocalDateTime createdAt) {
        return save(User.builder()
                .username(username)
                .password(STORED_PASSWORD)
                .nickname("별명_" + username)
                .status(status)
                .role(role)
                .build(), createdAt);
    }

    /** 가입 일시는 저장할 때 자동으로 채워지므로, 순서와 형식을 정확히 보려고 저장한 뒤 바꾼다. */
    User save(User user, LocalDateTime createdAt) {
        User saved = userRepository.save(user);
        jdbcTemplate.update("update users set created_at = ? where id = ?", createdAt, saved.getId());
        return saved;
    }

    /** 감정 태그 하나가 달린 감상 기록을 SQL 로 넣고 id 를 돌려준다. */
    long saveRecord(User user) {
        jdbcTemplate.update("""
                insert into watch_record (title, watched_date, immersion, story, taste, rating, user_id, created_at, updated_at)
                values ('기록', DATE '2026-03-01', 'GOOD', 'CONVINCING', 'MATCH', 4.5, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, user.getId());
        Long id = jdbcTemplate.queryForObject("select max(id) from watch_record where user_id = ?", Long.class, user.getId());
        jdbcTemplate.update("insert into watch_record_emotion (watch_record_id, emotion) values (?, 'FUNNY')", id);
        return id;
    }

    int recordCount(User user) {
        return jdbcTemplate.queryForObject("select count(*) from watch_record where user_id = ?", Integer.class, user.getId());
    }

    int emotionCount(long recordId) {
        return jdbcTemplate.queryForObject("select count(*) from watch_record_emotion where watch_record_id = ?",
                Integer.class, recordId);
    }

    UserStatus storedStatus(User user) {
        return userRepository.findById(user.getId()).orElseThrow().getStatus();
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
