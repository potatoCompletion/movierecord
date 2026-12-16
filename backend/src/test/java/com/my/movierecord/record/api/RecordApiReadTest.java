package com.my.movierecord.record.api;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import jakarta.persistence.EntityManagerFactory;
import java.time.LocalDate;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code GET /api/records}, {@code GET /api/records/{recordId}}. 응답은 {@code api/openapi.yaml}로 검증한다. */
class RecordApiReadTest extends RecordApiTestSupport {

    private static final LocalDate DAY = LocalDate.of(2024, 6, 1);

    @Autowired
    EntityManagerFactory entityManagerFactory;

    @Autowired
    JdbcTemplate jdbcTemplate;

    // ===== 목록 =====

    @Test
    void 목록_기본값은_최신순_20건이고_페이지_정보를_준다() throws Exception {
        for (int i = 0; i < 21; i++) {
            saveRecord(owner, "영화" + i, DAY.plusDays(i), "4.5");
        }

        mockMvc.perform(get("/api/records"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.content", hasSize(20)))
                .andExpect(jsonPath("$.content[0].title").value("영화20"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(21))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(false))
                // Spring Page 를 그대로 직렬화하지 않는다.
                .andExpect(jsonPath("$.pageable").doesNotExist())
                .andExpect(jsonPath("$.numberOfElements").doesNotExist());

        mockMvc.perform(get("/api/records").queryParam("page", "1"))
                .andExpect(jsonPath("$.content[*].title", contains("영화0")))
                .andExpect(jsonPath("$.first").value(false))
                .andExpect(jsonPath("$.last").value(true));
    }

    @Test
    void 목록_항목은_카드에_필요한_값만_싣는다() throws Exception {
        Long id = saveRecord(owner, "인셉션", DAY, "4.5");

        mockMvc.perform(get("/api/records"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.content[0].id").value(id))
                .andExpect(jsonPath("$.content[0].watchedDate").value("2024-06-01"))
                .andExpect(jsonPath("$.content[0].thumbnailUrl").value(nullValue()))
                .andExpect(jsonPath("$.content[0].rating").value(4.5))
                .andExpect(jsonPath("$.content[0].emotions", contains("FUNNY", "LINGERING")))
                .andExpect(jsonPath("$.content[0].oneLiner").value("한줄평"))
                .andExpect(jsonPath("$.content[0].nickname").value("영화광"))
                .andExpect(jsonPath("$.content[0].editable").value(false))
                .andExpect(jsonPath("$.content[0].goodPoints").doesNotExist())
                .andExpect(jsonPath("$.content[0].createdAt").doesNotExist());
    }

    @Test
    void 목록은_비어_있거나_마지막_페이지를_넘으면_빈_목록() throws Exception {
        mockMvc.perform(get("/api/records"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalPages").value(0))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(true));

        saveRecord(owner, "하나", DAY, "4.5");
        // 허용하는 가장 큰 페이지·크기도 500 이 되지 않는다.
        mockMvc.perform(get("/api/records").queryParam("page", "1000000").queryParam("size", "50"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void 정렬은_최신순_별점순_제목순() throws Exception {
        saveRecord(owner, "나", DAY.plusDays(2), "3.0");
        saveRecord(owner, "가", DAY, "4.0");
        saveRecord(owner, "다", DAY.plusDays(1), "5.0");

        mockMvc.perform(get("/api/records").queryParam("sort", "latest"))
                .andExpect(jsonPath("$.content[*].title", contains("나", "다", "가")));
        mockMvc.perform(get("/api/records").queryParam("sort", "rating"))
                .andExpect(jsonPath("$.content[*].title", contains("다", "가", "나")));
        mockMvc.perform(get("/api/records").queryParam("sort", "title"))
                .andExpect(jsonPath("$.content[*].title", contains("가", "나", "다")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "page=abc", "page=1000001", "page=99999999999", "size=0", "size=51", "size=abc",
            "sort=unknown", "sort=LATEST", "filter=unknown", "filter=MINE"})
    void 목록_파라미터가_허용_밖이면_400(String query) throws Exception {
        mockMvc.perform(get("/api/records?" + query))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void 내_기록만_보기는_로그인한_사용자의_기록만_공개_이름으로_준다() throws Exception {
        saveRecord(owner, "내 것", DAY, "4.5");
        saveRecord(other, "남의 것", DAY, "4.5");

        mockMvc.perform(as(owner, get("/api/records").queryParam("filter", "mine")))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.content[*].title", contains("내 것")))
                .andExpect(jsonPath("$.content[0].editable").value(true));

        // 닉네임이 없는 사용자는 내 목록에서도 아이디가 아니라 공개 이름이다.
        mockMvc.perform(as(other, get("/api/records").queryParam("filter", "mine")))
                .andExpect(jsonPath("$.content[*].title", contains("남의 것")))
                .andExpect(jsonPath("$.content[0].nickname").value("관객"))
                .andExpect(content().string(not(containsString("rec_other"))));
    }

    @Test
    void 내_기록만_보기는_비로그인이면_401() throws Exception {
        mockMvc.perform(get("/api/records").queryParam("filter", "mine"))
                .andExpect(status().isUnauthorized())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void 탈퇴한_사용자의_남은_토큰은_비로그인으로_본다() throws Exception {
        User withdrawn = saveUser("rec_gone", "떠난이", "ROLE_USER", UserStatus.WITHDRAWN);
        saveRecord(withdrawn, "남긴 기록", DAY, "4.5");

        mockMvc.perform(as(withdrawn, get("/api/records")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].editable").value(false));
        mockMvc.perform(as(withdrawn, get("/api/records").queryParam("filter", "mine")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void 목록의_editable은_작성자와_관리자만_true() throws Exception {
        saveRecord(owner, "영화광의 기록", DAY.plusDays(1), "4.5");
        saveRecord(other, "관객의 기록", DAY, "4.5");

        mockMvc.perform(get("/api/records"))
                .andExpect(jsonPath("$.content[*].editable", contains(false, false)));
        mockMvc.perform(as(owner, get("/api/records")))
                .andExpect(jsonPath("$.content[*].editable", contains(true, false)));
        mockMvc.perform(as(admin, get("/api/records")))
                .andExpect(jsonPath("$.content[*].editable", contains(true, true)));
    }

    /** 기록 수가 늘어도 쿼리 수는 같다: 사용자, 기록(작성자·작품 조인), 전체 수, 감정(한 번에). */
    @Test
    void 목록_쿼리_수는_기록_수와_무관하다() throws Exception {
        for (int i = 0; i < 4; i++) {
            User author = saveUser("rec_author" + i, "작성자" + i, "ROLE_USER", UserStatus.ACTIVE);
            saveRecordWithContent(author, 100 + i, "movie", "/p" + i + ".jpg");
        }
        // 마지막 페이지가 아니어야 전체 수 쿼리가 생략되지 않으므로 size 를 전체보다 작게 둔다.
        assertThat(statementsFor(1)).isEqualTo(4);
        assertThat(statementsFor(3)).isEqualTo(4);
    }

    private long statementsFor(int size) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            mockMvc.perform(as(owner, get("/api/records").queryParam("size", String.valueOf(size))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content", hasSize(size)));
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    // ===== 상세 =====

    @Test
    void 상세는_enum_이름과_연결된_작품을_준다() throws Exception {
        Long id = saveRecordWithContent(owner, 27205, "movie", "/p.jpg");

        mockMvc.perform(get("/api/records/" + id))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.watchedDate").value("2024-06-01"))
                .andExpect(jsonPath("$.thumbnailUrl").value("https://image.tmdb.org/t/p/w342/p.jpg"))
                .andExpect(jsonPath("$.rating").value(3.0))
                .andExpect(jsonPath("$.immersion").value("NORMAL"))
                .andExpect(jsonPath("$.story").value("SO_SO"))
                .andExpect(jsonPath("$.emotions", contains("NONE")))
                .andExpect(jsonPath("$.taste").value("MISMATCH"))
                .andExpect(jsonPath("$.oneLiner").value(nullValue()))
                .andExpect(jsonPath("$.nickname").value("영화광"))
                .andExpect(jsonPath("$.content.tmdbId").value(27205))
                .andExpect(jsonPath("$.content.mediaType").value("movie"))
                .andExpect(jsonPath("$.content.posterPath").value("/p.jpg"))
                .andExpect(jsonPath("$.createdAt").doesNotExist())
                .andExpect(jsonPath("$.updatedAt").doesNotExist());
    }

    @Test
    void 상세_작품을_고르지_않은_기록은_content가_null() throws Exception {
        Long id = saveRecord(owner, "제목만", DAY, "4.5");

        mockMvc.perform(get("/api/records/" + id))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.content").value(nullValue()))
                .andExpect(jsonPath("$.goodPoints").value("좋았던 점"))
                .andExpect(jsonPath("$.badPoints").value("아쉬웠던 점"));
    }

    @Test
    void 상세_작품_종류가_movie_tv가_아닌_예전_연결은_content에_싣지_않는다() throws Exception {
        Long id = saveRecord(owner, "예전 기록", DAY, "4.5");
        jdbcTemplate.update("INSERT INTO content (tmdb_id, media_type, poster_path) VALUES (1, 'Movie', '/p.jpg')");
        jdbcTemplate.update(
                "UPDATE watch_record SET content_tmdb_id = 1, content_media_type = 'Movie' WHERE id = ?", id);

        mockMvc.perform(get("/api/records/" + id))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.content").value(nullValue()));
    }

    @Test
    void 상세의_editable은_작성자와_관리자만_true() throws Exception {
        Long id = saveRecord(owner, "기록", DAY, "4.5");

        mockMvc.perform(get("/api/records/" + id)).andExpect(jsonPath("$.editable").value(false));
        mockMvc.perform(as(other, get("/api/records/" + id))).andExpect(jsonPath("$.editable").value(false));
        mockMvc.perform(as(owner, get("/api/records/" + id))).andExpect(jsonPath("$.editable").value(true));
        mockMvc.perform(as(admin, get("/api/records/" + id))).andExpect(jsonPath("$.editable").value(true));
    }

    @Test
    void 없는_기록은_404_RECORD_NOT_FOUND() throws Exception {
        mockMvc.perform(get("/api/records/999999"))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("RECORD_NOT_FOUND"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "0", "-1", "1.5", "99999999999999999999"})
    void 기록_id_형식이_틀리면_400(String id) throws Exception {
        mockMvc.perform(get("/api/records/" + id))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    // ===== 공통 =====

    /** 작성자 본인이 봐도 사용자 식별자와 아이디는 나가지 않는다. */
    @Test
    void 응답에_사용자_식별자와_아이디가_없다() throws Exception {
        Long id = saveRecord(other, "기록", DAY, "4.5");

        for (String path : List.of("/api/records", "/api/records/" + id)) {
            for (User viewer : List.of(other, admin)) {
                mockMvc.perform(as(viewer, get(path)))
                        .andExpect(status().isOk())
                        .andExpect(content().string(not(containsString("userId"))))
                        .andExpect(content().string(not(containsString("username"))))
                        .andExpect(content().string(not(containsString("rec_other"))));
            }
        }
    }

    @Test
    void 응답은_공유_캐시에_남지_않는다() throws Exception {
        Long id = saveRecord(owner, "기록", DAY, "4.5");

        for (String path : List.of("/api/records", "/api/records/" + id)) {
            mockMvc.perform(get(path))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
            mockMvc.perform(as(owner, get(path)))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
        }
    }
}
