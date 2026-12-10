package com.my.movierecord.record.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.config.JpaAuditingConfig;
import com.my.movierecord.movie.service.ContentService;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.enums.Emotion;
import com.my.movierecord.record.enums.Immersion;
import com.my.movierecord.record.enums.Story;
import com.my.movierecord.record.enums.Taste;
import com.my.movierecord.record.exception.RecordAccessDeniedException;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 감상 기록 수정·삭제 권한을 서비스가 검사하는지 실제 JPA·Flyway 스키마로 확인한다.
 * 작성자와 관리자만 바꿀 수 있고, 그 밖의 사용자가 요청하면 거부하며 DB 는 그대로다.
 */
@DataJpaTest
@ActiveProfiles("test")
@Import({JpaAuditingConfig.class, WatchRecordService.class, ContentService.class, TmdbImageUrlProvider.class})
class WatchRecordOwnershipTest {

    @Autowired
    TestEntityManager entityManager;

    @Autowired
    WatchRecordService watchRecordService;

    Long ownerId;
    Long otherId;
    Long adminId;
    Long recordId;

    @BeforeEach
    void setUp() {
        ownerId = persistUser("owner", "ROLE_USER");
        otherId = persistUser("other", "ROLE_USER");
        adminId = persistUser("admin", "ROLE_ADMIN");
        recordId = watchRecordService.create(command("원래 제목", ownerId)).getId();
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void 다른_사용자의_수정은_거부되고_DB는_바뀌지_않는다() {
        assertThatThrownBy(() -> watchRecordService.update(recordId, otherId, command("바뀐 제목", otherId)))
                .isInstanceOf(RecordAccessDeniedException.class);
        entityManager.flush();
        entityManager.clear();

        WatchRecord stored = watchRecordService.get(recordId);
        assertThat(stored.getTitle()).isEqualTo("원래 제목");
        assertThat(stored.getUser().getId()).isEqualTo(ownerId);
    }

    @Test
    void 다른_사용자의_삭제는_거부되고_기록은_남는다() {
        assertThatThrownBy(() -> watchRecordService.delete(recordId, otherId))
                .isInstanceOf(RecordAccessDeniedException.class);
        entityManager.flush();
        entityManager.clear();

        assertThat(entityManager.find(WatchRecord.class, recordId)).isNotNull();
    }

    @Test
    void 다른_사용자는_수정_화면용_기록도_받지_못한다() {
        assertThatThrownBy(() -> watchRecordService.getForEdit(recordId, otherId))
                .isInstanceOf(RecordAccessDeniedException.class);
    }

    @Test
    void 작성자는_수정하고_삭제할_수_있다() {
        watchRecordService.update(recordId, ownerId, command("바뀐 제목", ownerId));
        entityManager.flush();
        entityManager.clear();
        assertThat(watchRecordService.get(recordId).getTitle()).isEqualTo("바뀐 제목");

        watchRecordService.delete(recordId, ownerId);
        entityManager.flush();
        entityManager.clear();
        assertThat(entityManager.find(WatchRecord.class, recordId)).isNull();
    }

    @Test
    void 관리자는_다른_사용자의_기록도_수정하고_삭제할_수_있다() {
        watchRecordService.update(recordId, adminId, command("관리자 수정", adminId));
        entityManager.flush();
        entityManager.clear();
        WatchRecord stored = watchRecordService.get(recordId);
        assertThat(stored.getTitle()).isEqualTo("관리자 수정");
        assertThat(stored.getUser().getId()).as("작성자는 바뀌지 않는다").isEqualTo(ownerId);

        watchRecordService.delete(recordId, adminId);
        entityManager.flush();
        entityManager.clear();
        assertThat(entityManager.find(WatchRecord.class, recordId)).isNull();
    }

    private Long persistUser(String username, String role) {
        return entityManager.persistAndFlush(User.builder()
                .username(username)
                .password("password")
                .name(username)
                .role(role)
                .build()).getId();
    }

    private static WatchRecordSaveCommand command(String title, Long userId) {
        return new WatchRecordSaveCommand(
                title, LocalDate.of(2024, 6, 1), 550L, "movie", "/poster.jpg", "한줄평",
                Immersion.GOOD, Story.CONVINCING, Set.of(Emotion.FUNNY), null, null,
                Taste.MATCH, new BigDecimal("4.5"), userId);
    }
}
