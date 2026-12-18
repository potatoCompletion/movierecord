package com.my.movierecord.record.api;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.enums.Emotion;
import com.my.movierecord.record.enums.Immersion;
import com.my.movierecord.record.enums.Story;
import com.my.movierecord.record.enums.Taste;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code POST /api/records}, {@code PUT·DELETE /api/records/{recordId}}. 저장 결과는 DB 에서 다시 읽어 확인한다. */
class RecordApiWriteTest extends RecordApiTestSupport {

    private static final LocalDate DAY = LocalDate.of(2024, 6, 1);

    private static final String VALID = """
            {"title":"인셉션","watchedDate":"2024-07-02","tmdbId":27205,"mediaType":"movie","posterPath":"/p.jpg",
             "oneLiner":"꿈속의 꿈","immersion":"GOOD","story":"SO_SO","emotions":["TENSE","LINGERING"],
             "goodPoints":"연출","badPoints":null,"taste":"MATCH","rating":4.5}""";

    // ===== 작성 =====

    @Test
    void 작성하면_201과_Location_저장한_기록을_준다() throws Exception {
        MvcResult result = mockMvc.perform(withCsrf(as(owner, json(post("/api/records"), VALID))))
                .andExpect(status().isCreated())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.title").value("인셉션"))
                .andExpect(jsonPath("$.watchedDate").value("2024-07-02"))
                .andExpect(jsonPath("$.rating").value(4.5))
                .andExpect(jsonPath("$.emotions", contains("TENSE", "LINGERING")))
                .andExpect(jsonPath("$.nickname").value("영화광"))
                .andExpect(jsonPath("$.editable").value(true))
                .andExpect(jsonPath("$.content.tmdbId").value(27205))
                .andExpect(jsonPath("$.thumbnailUrl").value("https://image.tmdb.org/t/p/w342/p.jpg"))
                .andReturn();

        WatchRecord saved = watchRecordRepository.findAll().getFirst();
        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).isEqualTo("/api/records/" + saved.getId());
        WatchRecord record = stored(saved.getId());
        assertThat(record.getUser().getId()).isEqualTo(owner.getId());
        assertThat(record.getRating()).isEqualByComparingTo("4.5");
        assertThat(record.getImmersion()).isEqualTo(Immersion.GOOD);
        assertThat(record.getStory()).isEqualTo(Story.SO_SO);
        assertThat(record.getEmotions()).containsExactlyInAnyOrder(Emotion.TENSE, Emotion.LINGERING);
        assertThat(record.getTaste()).isEqualTo(Taste.MATCH);
        assertThat(record.getBadPoints()).isNull();
    }

    @Test
    void 요청_본문의_작성자_관련_값은_쓰지_않는다() throws Exception {
        String body = VALID.replaceFirst("\\{", "{\"id\":1,\"userId\":" + other.getId()
                + ",\"username\":\"rec_other\",\"nickname\":\"사칭\",");

        mockMvc.perform(withCsrf(as(owner, json(post("/api/records"), body))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nickname").value("영화광"))
                .andExpect(content().string(not(containsString("userId"))));

        Long id = watchRecordRepository.findAll().getFirst().getId();
        assertThat(stored(id).getUser().getId()).isEqualTo(owner.getId());
    }

    @Test
    void 작품_없이_같은_감정을_여러_번_보내도_저장한다() throws Exception {
        String body = """
                {"title":"제목만","watchedDate":"2024-07-02","immersion":"BAD","story":"BAD",
                 "emotions":["SAD","SAD"],"taste":"MISMATCH","rating":1}""";

        mockMvc.perform(withCsrf(as(owner, json(post("/api/records"), body))))
                .andExpect(status().isCreated())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.emotions", contains("SAD")))
                .andExpect(jsonPath("$.rating").value(1.0));
    }

    @Test
    void 비로그인_작성은_401() throws Exception {
        mockMvc.perform(withCsrf(json(post("/api/records"), VALID)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        assertThat(watchRecordRepository.count()).isZero();
    }

    @Test
    void 탈퇴한_사용자의_남은_토큰으로는_작성할_수_없다() throws Exception {
        User withdrawn = saveUser("rec_gone", "떠난이", "ROLE_USER", UserStatus.SUSPENDED);

        mockMvc.perform(withCsrf(as(withdrawn, json(post("/api/records"), VALID))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        assertThat(watchRecordRepository.count()).isZero();
    }

    @Test
    void CSRF_토큰이_없으면_작성_수정_삭제_모두_403() throws Exception {
        Long id = saveRecord(owner, "원래 제목", DAY, "4.5");

        for (var request : List.of(json(post("/api/records"), VALID), json(put("/api/records/" + id), VALID),
                delete("/api/records/" + id))) {
            mockMvc.perform(as(owner, request))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        }
        assertThat(watchRecordRepository.count()).isEqualTo(1);
        assertThat(stored(id).getTitle()).isEqualTo("원래 제목");
    }

    // ===== 검증 =====

    @ParameterizedTest(name = "별점 {0} → {1}")
    @CsvSource({
            "0.0 , 400", "0 , 400", "0.5 , 201", "0.7 , 400", "4.25 , 400", "4.5 , 201", "4.50 , 201", "5.0 , 201", "5.5 , 400",
            "-0.5 , 400", "0.49999999999999999999 , 400", "1e400 , 400", "1e2000000000 , 400", "1e-2000000000 , 400",
    })
    void 별점은_0점5부터_5점까지_0점5_단위(String rating, int expected) throws Exception {
        MvcResult result = mockMvc.perform(withCsrf(as(owner,
                        json(post("/api/records"), VALID.replace("\"rating\":4.5", "\"rating\":" + rating)))))
                .andExpect(status().is(expected))
                .andReturn();

        if (expected == 400) {
            assertThat(result.getResponse().getContentAsString())
                    .contains("VALIDATION_FAILED").contains("\"field\":\"rating\"");
        }
        assertThat(watchRecordRepository.count()).isEqualTo(expected == 201 ? 1 : 0);
    }

    @Test
    void 별점_단위_오류는_고정_문구로_알린다() throws Exception {
        mockMvc.perform(withCsrf(as(owner,
                        json(post("/api/records"), VALID.replace("\"rating\":4.5", "\"rating\":4.25")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].message").value("별점은 0.5점 단위로 선택해주세요."));
    }

    @Test
    void 필수_값이_모두_빠지면_RecordForm_문구로_필드마다_알린다() throws Exception {
        for (String language : List.of("ko", "en")) {
            mockMvc.perform(withCsrf(as(owner, json(post("/api/records"), "{}")))
                            .header(HttpHeaders.ACCEPT_LANGUAGE, language))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("title", "watchedDate", "immersion",
                            "story", "emotions", "taste", "rating")))
                    .andExpect(jsonPath("$.errors[*].message", containsInAnyOrder("제목은 필수입니다.", "감상일은 필수입니다.",
                            "몰입감을 선택해주세요.", "스토리를 선택해주세요.", "감정을 1개 이상 선택해주세요.",
                            "내 취향 여부를 선택해주세요.", "별점을 선택해주세요.")));
        }
    }

    @Test
    void 작품_종류_없이_tmdbId만_보내면_mediaType_오류로_알린다() throws Exception {
        mockMvc.perform(withCsrf(as(owner, json(post("/api/records"), VALID.replace("\"mediaType\":\"movie\",", "")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("mediaType"))
                .andExpect(content().string(not(containsString("contentSelectionValid"))));
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(delimiter = '|', value = {
            "\"title\":\"인셉션\"                | \"title\":\" \"                 | title",
            "\"posterPath\":\"/p.jpg\"           | \"posterPath\":\"https://example.com/p.jpg\" | posterPath",
            "\"emotions\":[\"TENSE\",\"LINGERING\"] | \"emotions\":[]               | emotions",
            "\"emotions\":[\"TENSE\",\"LINGERING\"] | \"emotions\":null             | emotions",
            "\"emotions\":[\"TENSE\",\"LINGERING\"] | \"emotions\":[null]           | emotions",
            "\"emotions\":[\"TENSE\",\"LINGERING\"] | \"emotions\":[\"TENSE\",null] | emotions",
            "\"watchedDate\":\"2024-07-02\"      | \"watchedDate\":\"+12024-07-02\" | watchedDate",
            "\"watchedDate\":\"2024-07-02\"      | \"watchedDate\":20240702       | watchedDate",
    })
    void 잘못된_값은_요청_필드_이름으로_알린다(String from, String to, String field) throws Exception {
        assertThat(VALID).contains(from);
        mockMvc.perform(withCsrf(as(owner, json(post("/api/records"), VALID.replace(from, to)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field", hasItem(field)));
        assertThat(watchRecordRepository.count()).isZero();
    }

    /** JSON 으로 읽을 수 없는 본문. 기존 API 처럼 필드 목록 없이 400 이다. */
    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(delimiter = '|', value = {
            "\"immersion\":\"GOOD\"          | \"immersion\":\"GREAT\"",
            "\"immersion\":\"GOOD\"          | \"immersion\":\"\"",
            "\"immersion\":\"GOOD\"          | \"immersion\":0",
            "\"mediaType\":\"movie\"         | \"mediaType\":\"Movie\"",
            "\"tmdbId\":27205,\"mediaType\":\"movie\" | \"mediaType\":\"person\"",
            "\"emotions\":[\"TENSE\",        | \"emotions\":[\"HAPPY\",",
            "\"watchedDate\":\"2024-07-02\"  | \"watchedDate\":\"2024-02-30\"",
            "\"watchedDate\":\"2024-07-02\"  | \"watchedDate\":\"어제\"",
            "\"rating\":4.5                  | \"rating\":\"다섯\"",
            "\"rating\":4.5                  | \"rating\":{}",
            "\"rating\":4.5                  | \"rating\":NaN",
            "\"rating\":4.5}                 | \"rating\":4.5",
    })
    void 읽을_수_없는_본문은_500이_아니라_400(String from, String to) throws Exception {
        assertThat(VALID).contains(from);
        mockMvc.perform(withCsrf(as(owner, json(post("/api/records"), VALID.replace(from, to)))))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(watchRecordRepository.count()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "[]", "\"text\""})
    void 객체가_아닌_본문도_400(String body) throws Exception {
        mockMvc.perform(withCsrf(as(owner, json(post("/api/records"), body))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    // ===== 수정 =====

    @Test
    void 작성자는_기록_전체를_바꾼다() throws Exception {
        Long id = saveRecord(owner, "원래 제목", DAY, "3.0");

        mockMvc.perform(withCsrf(as(owner, json(put("/api/records/" + id), VALID))))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.title").value("인셉션"))
                .andExpect(jsonPath("$.content.mediaType").value("movie"))
                .andExpect(jsonPath("$.editable").value(true));

        WatchRecord record = stored(id);
        assertThat(record.getTitle()).isEqualTo("인셉션");
        assertThat(record.getRating()).isEqualByComparingTo("4.5");
        assertThat(record.getEmotions()).containsExactlyInAnyOrder(Emotion.TENSE, Emotion.LINGERING);
        assertThat(record.getBadPoints()).as("보내지 않은 값은 비운다").isNull();
    }

    @Test
    void 관리자는_남의_기록을_수정하지만_작성자는_그대로다() throws Exception {
        Long id = saveRecord(owner, "원래 제목", DAY, "3.0");

        mockMvc.perform(withCsrf(as(admin, json(put("/api/records/" + id), VALID))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("영화광"))
                .andExpect(jsonPath("$.editable").value(true));

        assertThat(stored(id).getTitle()).isEqualTo("인셉션");
        assertThat(stored(id).getUser().getId()).isEqualTo(owner.getId());
    }

    @Test
    void 다른_사용자의_수정은_403이고_저장된_값은_그대로다() throws Exception {
        Long id = saveRecord(owner, "원래 제목", DAY, "3.0");

        mockMvc.perform(withCsrf(as(other, json(put("/api/records/" + id), VALID))))
                .andExpect(status().isForbidden())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("RECORD_FORBIDDEN"));

        assertUnchanged(id);
    }

    @Test
    void 비로그인_수정은_401이고_저장된_값은_그대로다() throws Exception {
        Long id = saveRecord(owner, "원래 제목", DAY, "3.0");

        mockMvc.perform(withCsrf(json(put("/api/records/" + id), VALID)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        assertUnchanged(id);
    }

    @Test
    void 입력_오류로_수정이_실패하면_저장된_값은_그대로다() throws Exception {
        Long id = saveRecord(owner, "원래 제목", DAY, "3.0");

        mockMvc.perform(withCsrf(as(owner,
                        json(put("/api/records/" + id), VALID.replace("\"rating\":4.5", "\"rating\":4.25")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("rating"));

        assertUnchanged(id);
    }

    /** 규칙 위반, 필수 값 누락, 읽을 수 없는 본문 어느 경우든 권한(403)·없는 기록(404)을 먼저 알린다. */
    @ParameterizedTest
    @ValueSource(strings = {"{\"title\":\"\"}", "{}", "{not json", "{\"immersion\":\"GREAT\"}", "", "RATING"})
    void 입력_오류와_겹치면_권한과_없는_기록을_먼저_알린다(String body) throws Exception {
        Long id = saveRecord(owner, "원래 제목", DAY, "3.0");
        String invalid = body.equals("RATING") ? VALID.replace("\"rating\":4.5", "\"rating\":4.25") : body;

        mockMvc.perform(withCsrf(as(other, json(put("/api/records/" + id), invalid))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("RECORD_FORBIDDEN"));
        mockMvc.perform(withCsrf(as(owner, json(put("/api/records/999999"), invalid))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RECORD_NOT_FOUND"));
        mockMvc.perform(withCsrf(as(owner, json(put("/api/records/" + id), invalid))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        assertUnchanged(id);
    }

    @Test
    void 없는_기록_수정은_404() throws Exception {
        mockMvc.perform(withCsrf(as(owner, json(put("/api/records/999999"), VALID))))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("RECORD_NOT_FOUND"));
    }

    private void assertUnchanged(Long id) {
        WatchRecord record = stored(id);
        assertThat(record.getTitle()).isEqualTo("원래 제목");
        assertThat(record.getWatchedDate()).isEqualTo(DAY);
        assertThat(record.getRating()).isEqualByComparingTo("3.0");
        assertThat(record.getEmotions()).containsExactlyInAnyOrder(Emotion.LINGERING, Emotion.FUNNY);
        assertThat(record.getUser().getId()).isEqualTo(owner.getId());
        assertThat(record.getContent()).isNull();
    }

    // ===== 삭제 =====

    @Test
    void 작성자와_관리자는_삭제할_수_있다() throws Exception {
        for (User requester : List.of(owner, admin)) {
            Long id = saveRecord(owner, "기록", DAY, "4.5");

            mockMvc.perform(withCsrf(as(requester, delete("/api/records/" + id))))
                    .andExpect(status().isNoContent())
                    .andExpect(openApi().isValid(SPEC))
                    .andExpect(content().string(""));

            assertThat(watchRecordRepository.existsById(id)).isFalse();
            mockMvc.perform(get("/api/records/" + id)).andExpect(status().isNotFound());
        }
    }

    @Test
    void 다른_사용자와_비로그인은_삭제할_수_없다() throws Exception {
        Long id = saveRecord(owner, "기록", DAY, "4.5");

        mockMvc.perform(withCsrf(as(other, delete("/api/records/" + id))))
                .andExpect(status().isForbidden())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("RECORD_FORBIDDEN"));
        mockMvc.perform(withCsrf(delete("/api/records/" + id)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        assertThat(watchRecordRepository.existsById(id)).isTrue();
    }

    @Test
    void 없는_기록_삭제는_404() throws Exception {
        mockMvc.perform(withCsrf(as(owner, delete("/api/records/999999"))))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("RECORD_NOT_FOUND"));
    }
}
