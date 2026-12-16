package com.my.movierecord.record.api;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.security.JwtProvider;
import com.my.movierecord.movie.repository.ContentRepository;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.enums.Emotion;
import com.my.movierecord.record.enums.Immersion;
import com.my.movierecord.record.enums.Story;
import com.my.movierecord.record.enums.Taste;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.record.service.WatchRecordSaveCommand;
import com.my.movierecord.record.service.WatchRecordService;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 감상 기록 API 테스트의 공통 준비. 전체 컨텍스트와 실제 DB(H2)로 요청부터 저장까지 본다.
 *
 * <p>테스트 트랜잭션을 두지 않는다. 요청마다 실제 트랜잭션이 끝나야 지연 로딩·롤백이 운영과 같다. 만든 데이터는 직접 지운다.
 * 로그인은 {@code ACCESS_TOKEN} 쿠키, CSRF 는 SPA 와 같은 방법({@code GET /api/auth/csrf} 쿠키 → 헤더)을 쓴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
// XSRF-TOKEN 쿠키를 실제로 발급받아 쓰므로, csrf() 후처리기가 저장소를 바꿔 둔 컨텍스트를 이어 받지 않게 새로 시작한다(docs/testing.md).
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
abstract class RecordApiTestSupport {

    static final String SPEC = Path.of(System.getProperty("openapi.spec", "../api/openapi.yaml"))
            .toAbsolutePath().normalize().toString();

    private static final String XSRF_COOKIE = "XSRF-TOKEN";
    private static final String XSRF_HEADER = "X-XSRF-TOKEN";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JwtProvider jwtProvider;

    @Autowired
    UserRepository userRepository;

    @Autowired
    WatchRecordRepository watchRecordRepository;

    @Autowired
    ContentRepository contentRepository;

    @Autowired
    WatchRecordService watchRecordService;

    User owner;
    User other;
    User admin;

    @BeforeEach
    void setUpUsers() {
        owner = saveUser("rec_owner", "영화광", "ROLE_USER", UserStatus.ACTIVE);
        other = saveUser("rec_other", null, "ROLE_USER", UserStatus.ACTIVE);
        admin = saveUser("rec_admin", "운영자", "ROLE_ADMIN", UserStatus.ACTIVE);
    }

    @AfterEach
    void cleanUp() {
        watchRecordRepository.deleteAll();
        contentRepository.deleteAll();
        userRepository.deleteAll();
    }

    User saveUser(String username, String nickname, String role, UserStatus status) {
        return userRepository.save(User.builder()
                .username(username)
                .password("{noop}unused")
                .name("이름")
                .nickname(nickname)
                .status(status)
                .role(role)
                .build());
    }

    Long saveRecord(User author, String title, LocalDate watchedDate, String rating) {
        return watchRecordService.create(new WatchRecordSaveCommand(
                title, watchedDate, null, null, null, "한줄평", Immersion.GOOD, Story.CONVINCING,
                Set.of(Emotion.LINGERING, Emotion.FUNNY), "좋았던 점", "아쉬웠던 점", Taste.MATCH,
                new BigDecimal(rating), author.getId())).getId();
    }

    Long saveRecordWithContent(User author, long tmdbId, String mediaType, String posterPath) {
        return watchRecordService.create(new WatchRecordSaveCommand(
                "작품 기록", LocalDate.of(2024, 6, 1), tmdbId, mediaType, posterPath, null, Immersion.NORMAL,
                Story.SO_SO, Set.of(Emotion.NONE), null, null, Taste.MISMATCH,
                new BigDecimal("3.0"), author.getId())).getId();
    }

    WatchRecord stored(Long id) {
        return watchRecordService.get(id);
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

    MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
