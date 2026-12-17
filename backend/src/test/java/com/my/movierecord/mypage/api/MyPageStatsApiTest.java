package com.my.movierecord.mypage.api;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.record.enums.Emotion;
import com.my.movierecord.record.enums.Immersion;
import com.my.movierecord.record.enums.Story;
import com.my.movierecord.record.enums.Taste;
import com.my.movierecord.record.service.WatchRecordSaveCommand;
import com.my.movierecord.record.service.WatchRecordService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code GET /api/me/stats}. 오늘은 2026-03-01(Asia/Seoul)로 고정한다. */
class MyPageStatsApiTest extends MyPageApiTestSupport {

    @Autowired
    WatchRecordService watchRecordService;

    @Test
    void 비로그인은_401() throws Exception {
        mockMvc.perform(get("/api/me/stats"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void 탈퇴한_사용자의_남은_토큰은_401() throws Exception {
        User withdrawn = saveUser("mp_gone", "떠난이", UserStatus.WITHDRAWN);

        mockMvc.perform(as(withdrawn, get("/api/me/stats")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    /** 다른 사용자의 기록만 있는 상태다. 내 통계에 섞이면 0 이 아니게 된다. */
    @Test
    void 기록이_없으면_평균과_취향_적중률은_null이고_12개월은_모두_0() throws Exception {
        saveRecord(other, LocalDate.of(2026, 3, 1), "5.0", Taste.MATCH, Set.of(Emotion.SAD));

        mockMvc.perform(as(me, get("/api/me/stats")))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.totalCount").value(0))
                .andExpect(jsonPath("$.yearlyCount").value(0))
                .andExpect(jsonPath("$.monthlyCount").value(0))
                .andExpect(jsonPath("$.averageRating").value(nullValue()))
                .andExpect(jsonPath("$.tasteMatchRate").value(nullValue()))
                .andExpect(jsonPath("$.monthlyCounts", hasSize(12)))
                .andExpect(jsonPath("$.monthlyCounts[?(@.count != 0)]", hasSize(0)))
                .andExpect(jsonPath("$.emotionDistribution", hasSize(0)));
    }

    @Test
    void 내_기록만_집계해_12개월과_감정_분포를_준다() throws Exception {
        saveRecord(me, LocalDate.of(2026, 3, 1), "4.5", Taste.MATCH, Set.of(Emotion.TENSE, Emotion.LINGERING));
        saveRecord(me, LocalDate.of(2026, 1, 10), "4.0", Taste.MATCH, Set.of(Emotion.LINGERING));
        // 12개월 창의 첫날(포함)과 그 전날(제외)
        saveRecord(me, LocalDate.of(2025, 4, 1), "4.0", Taste.MISMATCH, Set.of(Emotion.FUNNY));
        saveRecord(me, LocalDate.of(2025, 3, 31), "4.5", Taste.MATCH, Set.of(Emotion.LINGERING));
        saveRecord(other, LocalDate.of(2026, 3, 1), "0.5", Taste.MISMATCH, Set.of(Emotion.SCARY));

        mockMvc.perform(as(me, get("/api/me/stats")))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.totalCount").value(4))
                .andExpect(jsonPath("$.yearlyCount").value(2))
                .andExpect(jsonPath("$.monthlyCount").value(1))
                // (4.5 + 4.0 + 4.0 + 4.5) / 4 = 4.25 → 4.3
                .andExpect(jsonPath("$.averageRating").value(4.3))
                .andExpect(jsonPath("$.tasteMatchRate").value(0.75))
                .andExpect(jsonPath("$.monthlyCounts[*].yearMonth", contains(
                        "2025-04", "2025-05", "2025-06", "2025-07", "2025-08", "2025-09",
                        "2025-10", "2025-11", "2025-12", "2026-01", "2026-02", "2026-03")))
                .andExpect(jsonPath("$.monthlyCounts[*].count", contains(1, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1)))
                // 많은 순, 같으면 이름 순. 3/5, 1/5, 나머지
                .andExpect(jsonPath("$.emotionDistribution[*].emotion", contains("LINGERING", "FUNNY", "TENSE")))
                .andExpect(jsonPath("$.emotionDistribution[*].count", contains(3, 1, 1)))
                .andExpect(jsonPath("$.emotionDistribution[*].percent", contains(60, 20, 20)));
    }

    @Test
    void 화면용_파생값은_싣지_않는다() throws Exception {
        saveRecord(me, LocalDate.of(2026, 3, 1), "4.0", Taste.MATCH, Set.of(Emotion.LINGERING));

        mockMvc.perform(as(me, get("/api/me/stats")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys()", containsInAnyOrder("totalCount", "yearlyCount", "monthlyCount",
                        "averageRating", "tasteMatchRate", "monthlyCounts", "emotionDistribution")))
                .andExpect(jsonPath("$.emotionDistribution[0].keys()",
                        containsInAnyOrder("emotion", "count", "percent")))
                .andExpect(jsonPath("$.monthlyCounts[0].keys()", containsInAnyOrder("yearMonth", "count")));
    }

    private void saveRecord(User author, LocalDate watchedDate, String rating, Taste taste, Set<Emotion> emotions) {
        watchRecordService.create(new WatchRecordSaveCommand(
                "통계용 기록", watchedDate, null, null, null, null, Immersion.GOOD, Story.CONVINCING,
                emotions, null, null, taste, new BigDecimal(rating), author.getId()));
    }
}
