package com.my.movierecord.auth.api;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.RefreshTokenRepository;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.security.JwtProvider;
import com.my.movierecord.auth.service.TokenService;
import com.my.movierecord.record.repository.TopRatingProjection;
import com.my.movierecord.record.repository.WatchRecordRepository;
import jakarta.servlet.http.Cookie;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 회원 탈퇴({@code POST /api/me/withdrawal}). 전체 컨텍스트와 실제 DB(H2)로 요청부터 삭제까지 본다. 결과는 DB 를 다시 읽어 확인한다.
 *
 * <p>테스트 트랜잭션을 두지 않는다. 파기가 한 트랜잭션으로 모두 반영되거나 모두 취소되는지 봐야 하기 때문이다. 만든 데이터는 직접 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
// XSRF-TOKEN 쿠키를 실제로 발급받아 쓰므로 새 컨텍스트로 시작한다(docs/testing.md).
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class AccountWithdrawalApiTest {

    private static final String URL = "/api/me/withdrawal";
    private static final String PASSWORD = "pass12345";
    private static final long TMDB_ID = 900_001L;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JwtProvider jwtProvider;

    @Autowired
    UserRepository userRepository;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    TokenService tokenService;

    @Autowired
    WatchRecordRepository watchRecordRepository;

    @MockitoSpyBean
    RefreshTokenRepository refreshTokenRepository;

    @Autowired
    JdbcTemplate jdbc;

    User member;
    User bystander;

    @BeforeEach
    void setUp() {
        jdbc.update("insert into content (tmdb_id, media_type, poster_path) values (?, 'movie', null)", TMDB_ID);
        member = saveLocal("wd_member", "ROLE_USER", UserStatus.ACTIVE);
        bystander = saveLocal("wd_other", "ROLE_USER", UserStatus.ACTIVE);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from watch_record_emotion");
        jdbc.update("delete from watch_record");
        jdbc.update("delete from refresh_tokens");
        jdbc.update("delete from users");
        jdbc.update("delete from content where tmdb_id = ?", TMDB_ID);
    }

    // ===== 성공 =====

    @Test
    void 비밀번호_회원이_탈퇴하면_계정_기록_감정_토큰이_지워지고_로그아웃된다() throws Exception {
        saveRecord(member, "5.0");
        saveRecord(member, "4.0");
        tokenService.issueTokenPair(member);
        tokenService.issueTokenPair(member);
        saveRecord(bystander, "3.0");
        tokenService.issueTokenPair(bystander);

        MvcResult result = mockMvc.perform(withCsrf(as(member, post(URL)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isNoContent())
                .andReturn();

        assertThat(userRepository.findById(member.getId())).isEmpty();
        assertThat(count("select count(*) from watch_record where user_id = ?", member.getId())).isZero();
        assertThat(count("select count(*) from refresh_tokens where user_id = ?", member.getId())).isZero();
        assertThat(count("select count(*) from watch_record_emotion")).as("다른 회원 기록의 감정만 남는다").isEqualTo(1);
        // 다른 회원은 그대로다
        assertThat(userRepository.findById(bystander.getId())).isPresent();
        assertThat(count("select count(*) from watch_record where user_id = ?", bystander.getId())).isEqualTo(1);
        assertThat(count("select count(*) from refresh_tokens where user_id = ?", bystander.getId())).isEqualTo(1);
        // 로그아웃: 인증 쿠키를 지운다
        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .anySatisfy(c -> assertThat(c).startsWith(CookieUtil.ACCESS_TOKEN + "=;").contains("Max-Age=0"))
                .anySatisfy(c -> assertThat(c).startsWith(CookieUtil.REFRESH_TOKEN + "=;").contains("Max-Age=0"));
    }

    @Test
    void 탈퇴하면_무라벨_평점과_TOP_평점_집계에서_빠진다() throws Exception {
        saveRecord(member, "5.0");
        saveRecord(bystander, "3.0");
        assertThat(topRated().getAvgRating()).isEqualTo(4.0);
        assertThat(watchRecordRepository.findByContent(TMDB_ID, "movie")).hasSize(2);

        withdraw(member, "{\"password\":\"" + PASSWORD + "\"}").andExpect(status().isNoContent());

        TopRatingProjection top = topRated();
        assertThat(top.getAvgRating()).isEqualTo(3.0);
        assertThat(top.getReviewCount()).isEqualTo(1L);
        assertThat(watchRecordRepository.findByContent(TMDB_ID, "movie"))
                .singleElement().satisfies(r -> assertThat(r.getUser().getId()).isEqualTo(bystander.getId()));
    }

    @Test
    void 소셜_회원은_확인_문구로_탈퇴한다() throws Exception {
        User social = saveSocial("google_wd-sub", "GOOGLE", "wd-sub");
        saveRecord(social, "4.5");
        tokenService.issueTokenPair(social);

        withdraw(social, "{\"confirmation\":\"회원 탈퇴\"}").andExpect(status().isNoContent());

        assertThat(userRepository.findById(social.getId())).isEmpty();
        assertThat(count("select count(*) from watch_record where user_id = ?", social.getId())).isZero();
        assertThat(count("select count(*) from refresh_tokens where user_id = ?", social.getId())).isZero();
    }

    /** 행을 남겨 막지 않으므로 같은 아이디로 다시 가입할 수 있다. 예전 액세스 토큰은 새 계정에 통하지 않는다(회원 id 가 다르다). */
    @Test
    void 탈퇴한_아이디로_다시_가입할_수_있고_예전_토큰은_새_계정에_통하지_않는다() throws Exception {
        Cookie oldAccess = accessCookie(member);
        withdraw(member, "{\"password\":\"" + PASSWORD + "\"}").andExpect(status().isNoContent());

        mockMvc.perform(withCsrf(post("/api/auth/signup"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"wd_member\",\"password\":\"pass12345\",\"passwordConfirm\":\"pass12345\","
                                + "\"ageConfirmed\":true}"))
                .andExpect(status().isCreated());
        jdbc.update("update users set status = 'ACTIVE' where username = 'wd_member'");

        mockMvc.perform(get("/api/me").cookie(oldAccess))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    // ===== 실패: 아무것도 지우지 않는다 =====

    @Test
    void 틀린_비밀번호는_400이고_아무것도_지우지_않는다() throws Exception {
        saveRecord(member, "5.0");
        tokenService.issueTokenPair(member);

        withdraw(member, "{\"password\":\"wrong-password\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("password"))
                .andExpect(jsonPath("$.errors[0].code").value("mismatch"));
        withdraw(member, "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("password"))
                .andExpect(jsonPath("$.errors[0].code").value("NotBlank"));
        // 비밀번호 회원에게 확인 문구만 보내도 통하지 않는다
        withdraw(member, "{\"confirmation\":\"회원 탈퇴\"}").andExpect(status().isBadRequest());

        assertUntouched(member, 1, 1);
    }

    @Test
    void 소셜_회원의_틀린_확인_문구는_400이고_아무것도_지우지_않는다() throws Exception {
        User social = saveSocial("naver_wd-id", "NAVER", "wd-id");
        saveRecord(social, "4.5");
        tokenService.issueTokenPair(social);

        for (String body : List.of("{}", "{\"confirmation\":\"탈퇴\"}", "{\"confirmation\":\" 회원 탈퇴\"}",
                "{\"password\":\"{noop}OAUTH_ACCOUNT_NO_PASSWORD\"}")) {
            withdraw(social, body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("confirmation"));
        }

        assertUntouched(social, 1, 1);
    }

    @Test
    void 관리자는_409이고_아무것도_지우지_않는다() throws Exception {
        User admin = saveLocal("wd_admin", "ROLE_ADMIN", UserStatus.ACTIVE);
        saveRecord(admin, "4.0");

        withdraw(admin, "{\"password\":\"" + PASSWORD + "\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANNOT_WITHDRAW_ADMIN"));

        assertUntouched(admin, 1, 0);
    }

    @Test
    void CSRF_토큰이_없으면_403이고_아무것도_지우지_않는다() throws Exception {
        saveRecord(member, "5.0");

        mockMvc.perform(as(member, post(URL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        assertUntouched(member, 1, 0);
    }

    @Test
    void 이용_정지된_회원의_남은_토큰은_401이고_아무것도_지우지_않는다() throws Exception {
        saveRecord(member, "5.0");
        jdbc.update("update users set status = 'SUSPENDED' where id = ?", member.getId());

        withdraw(member, "{\"password\":\"" + PASSWORD + "\"}")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        assertUntouched(member, 1, 0);
    }

    /** 기록·감정을 지운 뒤 토큰 삭제에서 실패하면, 앞서 지운 것까지 모두 되돌린다(일부만 지워진 상태가 남지 않는다). */
    @Test
    void 중간에_실패하면_모두_되돌리고_500() throws Exception {
        saveRecord(member, "5.0");
        tokenService.issueTokenPair(member);
        willThrow(new IllegalStateException("토큰 삭제 실패")).given(refreshTokenRepository).deleteAllOfUser(eq(member.getId()));

        withdraw(member, "{\"password\":\"" + PASSWORD + "\"}")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));

        assertUntouched(member, 1, 1);
    }

    // ===== 도우미 =====

    private void assertUntouched(User user, int records, int tokens) {
        assertThat(userRepository.findById(user.getId())).isPresent();
        assertThat(count("select count(*) from watch_record where user_id = ?", user.getId())).isEqualTo(records);
        assertThat(count("select count(*) from watch_record_emotion e join watch_record r on r.id = e.watch_record_id"
                + " where r.user_id = ?", user.getId())).isEqualTo(records);
        assertThat(count("select count(*) from refresh_tokens where user_id = ?", user.getId())).isEqualTo(tokens);
    }

    private org.springframework.test.web.servlet.ResultActions withdraw(User user, String body) throws Exception {
        return mockMvc.perform(withCsrf(as(user, post(URL))).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private TopRatingProjection topRated() {
        return watchRecordRepository.findTopRated(LocalDateTime.now().minusDays(1), PageRequest.of(0, 10)).stream()
                .filter(p -> p.getTmdbId() == TMDB_ID)
                .findFirst().orElseThrow();
    }

    private User saveLocal(String username, String role, UserStatus status) {
        return userRepository.save(User.builder()
                .username(username)
                .password(passwordEncoder.encode(PASSWORD))
                .nickname("닉_" + username)
                .status(status)
                .role(role)
                .build());
    }

    private User saveSocial(String username, String provider, String providerId) {
        return userRepository.save(User.builder()
                .username(username)
                .password("{noop}OAUTH_ACCOUNT_NO_PASSWORD")
                .nickname("닉_" + username)
                .status(UserStatus.ACTIVE)
                .role("ROLE_USER")
                .provider(provider)
                .providerId(providerId)
                .build());
    }

    /** 감정 태그 하나가 달린 기록을 넣는다. 작품은 집계 확인용 한 편이다. */
    private void saveRecord(User user, String rating) {
        jdbc.update("""
                insert into watch_record (title, watched_date, immersion, story, taste, rating, user_id, created_at, updated_at,
                                          content_tmdb_id, content_media_type)
                values ('작품', DATE '2026-03-01', 'GOOD', 'CONVINCING', 'MATCH', ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, ?, 'movie')
                """, new java.math.BigDecimal(rating), user.getId(), TMDB_ID);
        Long id = jdbc.queryForObject("select max(id) from watch_record where user_id = ?", Long.class, user.getId());
        jdbc.update("insert into watch_record_emotion (watch_record_id, emotion) values (?, 'FUNNY')", id);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private Cookie accessCookie(User user) {
        return new Cookie(CookieUtil.ACCESS_TOKEN, jwtProvider.createAccessToken(user.getUsername(), user.getId(),
                user.getRole(), user.getDisplayNickname(), "test-sid"));
    }

    private MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        return request.cookie(accessCookie(user));
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) throws Exception {
        Cookie xsrf = mockMvc.perform(get("/api/auth/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).as("GET /api/auth/csrf 가 XSRF-TOKEN 쿠키를 줘야 한다").isNotNull();
        return request.cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue());
    }
}
