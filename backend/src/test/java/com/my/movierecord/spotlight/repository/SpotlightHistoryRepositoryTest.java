package com.my.movierecord.spotlight.repository;

import com.my.movierecord.config.JpaAuditingConfig;
import com.my.movierecord.spotlight.domain.SpotlightHistory;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** 스포트라이트 이력을 날짜가 일치하는 것으로만 찾고, 폴백은 그 날짜보다 앞선 이력에서만 고르는지 검증한다. */
@DataJpaTest
@ActiveProfiles("test")
@Import(JpaAuditingConfig.class)
class SpotlightHistoryRepositoryTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 9);

    @Autowired
    SpotlightHistoryRepository repository;

    private SpotlightHistory save(long tmdbId, LocalDate selectedAt) {
        return repository.saveAndFlush(SpotlightHistory.builder()
                .tmdbId(tmdbId)
                .title("제목" + tmdbId)
                .selectedAt(selectedAt)
                .build());
    }

    @Test
    void 날짜가_일치하는_이력만_찾고_23시_워밍이_저장한_내일_이력은_오늘로_보지_않는다() {
        save(1L, TODAY.minusDays(1));
        save(3L, TODAY.plusDays(1));

        assertThat(repository.findFirstBySelectedAtOrderByIdAsc(TODAY)).isEmpty();
        assertThat(repository.findFirstBySelectedAtBeforeOrderBySelectedAtDescIdDesc(TODAY))
                .get().extracting(SpotlightHistory::getTmdbId).isEqualTo(1L);
    }

    @Test
    void 오늘_이력이_있으면_그것을_찾는다() {
        save(1L, TODAY.minusDays(1));
        save(2L, TODAY);
        save(3L, TODAY.plusDays(1));

        assertThat(repository.findFirstBySelectedAtOrderByIdAsc(TODAY))
                .get().extracting(SpotlightHistory::getTmdbId).isEqualTo(2L);
    }

    @Test
    void 같은_날짜가_두_번_저장돼_있어도_먼저_저장된_것_하나를_쓴다() {
        save(2L, TODAY);
        save(5L, TODAY);

        assertThat(repository.findFirstBySelectedAtOrderByIdAsc(TODAY))
                .get().extracting(SpotlightHistory::getTmdbId).isEqualTo(2L);
    }

    @Test
    void 폴백은_그_날짜보다_앞선_가장_최근_이력이다() {
        save(1L, TODAY.minusDays(3));
        save(2L, TODAY.minusDays(1));
        save(3L, TODAY);

        assertThat(repository.findFirstBySelectedAtBeforeOrderBySelectedAtDescIdDesc(TODAY))
                .get().extracting(SpotlightHistory::getTmdbId).isEqualTo(2L);
        assertThat(repository.findFirstBySelectedAtBeforeOrderBySelectedAtDescIdDesc(TODAY.minusDays(3))).isEmpty();
    }
}
