package com.my.movierecord.record.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.config.JpaAuditingConfig;
import com.my.movierecord.movie.domain.Content;
import com.my.movierecord.movie.service.ContentService;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.dto.RecordDetail;
import com.my.movierecord.record.dto.RecordForm;
import com.my.movierecord.record.dto.RecordListItem;
import com.my.movierecord.record.enums.Emotion;
import com.my.movierecord.record.enums.Immersion;
import com.my.movierecord.record.enums.Story;
import com.my.movierecord.record.enums.Taste;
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

/**
 * 현재 동작 고정 테스트: 수정 폼(RecordForm.fromEntity) → 저장(WatchRecordService.update) 왕복에서
 * {@code ContentService.findOrCreate} 는 이미 있는 Content 행을 그대로 돌려주고 posterPath 를 바꾸지 않는다.
 * 그래서 폼의 posterPath 가 비거나 달라도 기존 작품의 포스터는 유지된다. 실제 JPA·Flyway 스키마로 확인한다.
 */
@DataJpaTest
@ActiveProfiles("test")
@Import({JpaAuditingConfig.class, WatchRecordService.class, ContentService.class, TmdbImageUrlProvider.class})
class WatchRecordEditPosterTest {

    private static final long TMDB_ID = 550L;
    private static final String MEDIA_TYPE = "movie";
    private static final String POSTER = "/poster.jpg";

    @Autowired
    TestEntityManager entityManager;

    @Autowired
    WatchRecordService watchRecordService;

    @Autowired
    TmdbImageUrlProvider images;

    Long userId;

    @BeforeEach
    void setUp() {
        userId = entityManager.persistAndFlush(User.builder()
                .username("poster-user")
                .password("password")
                .name("포스터유저")
                .build()).getId();
    }

    @Test
    void 수정_폼은_기존_작품의_posterPath를_채운다() {
        Long id = createRecordWithPoster();

        RecordForm form = RecordForm.fromEntity(watchRecordService.get(id));

        assertThat(form.getTmdbId()).isEqualTo(TMDB_ID);
        assertThat(form.getMediaType()).isEqualTo(MEDIA_TYPE);
        assertThat(form.getPosterPath()).isEqualTo(POSTER);
    }

    @Test
    void 수정_폼을_그대로_저장하면_포스터가_유지된다() {
        Long id = createRecordWithPoster();
        RecordForm form = RecordForm.fromEntity(watchRecordService.get(id));
        form.setTitle("제목만 수정");

        watchRecordService.update(id, userId, form.toCommand(null));
        entityManager.flush();
        entityManager.clear();

        WatchRecord updated = watchRecordService.get(id);
        assertThat(updated.getTitle()).isEqualTo("제목만 수정");
        assertThat(updated.getContent().getPosterPath()).isEqualTo(POSTER);
    }

    @Test
    void posterPath가_비어_저장돼도_기존_작품의_포스터는_바뀌지_않는다() {
        Long id = createRecordWithPoster();
        RecordForm form = RecordForm.fromEntity(watchRecordService.get(id));
        form.setPosterPath(null);

        watchRecordService.update(id, userId, form.toCommand(null));
        entityManager.flush();
        entityManager.clear();

        assertThat(watchRecordService.get(id).getContent().getPosterPath()).isEqualTo(POSTER);
    }

    @Test
    void 저장된_posterPath가_TMDB_경로_형식이_아니면_폼에_옮기지_않고_화면에서는_포스터_없음() {
        Long id = createRecordWithPoster();
        entityManager.getEntityManager()
                .createQuery("update Content c set c.posterPath = :p")
                .setParameter("p", "/poster.jpg)")
                .executeUpdate();
        entityManager.clear();

        WatchRecord stored = watchRecordService.get(id);
        RecordForm form = RecordForm.fromEntity(stored);
        assertThat(form.getPosterPath()).isNull();
        assertThat(RecordDetail.from(stored, images).thumbnailUrl()).isNull();
        assertThat(RecordListItem.from(stored, images).thumbnailUrl()).isNull();

        // 폼 검증에 막히지 않고 저장되며, 기존 행은 바꾸지 않는다(현재 동작).
        form.setTitle("제목만 수정");
        watchRecordService.update(id, userId, form.toCommand(null));
        entityManager.flush();
        entityManager.clear();
        assertThat(watchRecordService.get(id).getTitle()).isEqualTo("제목만 수정");
    }

    @Test
    void 작품_종류가_허용_밖으로_저장된_연결은_수정_폼을_저장하면_해제된다() {
        // 검증이 없던 때 저장된 행을 흉내 낸다(서비스를 거치지 않고 직접 넣는다).
        Content legacy = Content.of(551L, "Movie");
        legacy.updatePosterPath(POSTER);
        entityManager.persist(legacy);
        Long id = entityManager.persistAndFlush(WatchRecord.builder()
                .title("예전 기록")
                .watchedDate(LocalDate.of(2024, 6, 1))
                .immersion(Immersion.GOOD)
                .story(Story.CONVINCING)
                .emotions(Set.of(Emotion.FUNNY))
                .taste(Taste.MATCH)
                .rating(new BigDecimal("4.0"))
                .user(entityManager.find(User.class, userId))
                .content(legacy)
                .build()).getId();
        entityManager.clear();

        RecordForm form = RecordForm.fromEntity(watchRecordService.get(id));
        assertThat(form.getTmdbId()).isNull();
        assertThat(form.isContentSelectionValid()).isTrue();

        watchRecordService.update(id, userId, form.toCommand(null));
        entityManager.flush();
        entityManager.clear();

        WatchRecord updated = watchRecordService.get(id);
        assertThat(updated.getContent()).as("허용 밖 작품 연결은 다음 저장 때 해제된다").isNull();
        assertThat(updated.getTitle()).isEqualTo("예전 기록");
    }

    private Long createRecordWithPoster() {
        RecordForm form = new RecordForm();
        form.setTitle("파이트 클럽");
        form.setWatchedDate(LocalDate.of(2024, 6, 1));
        form.setTmdbId(TMDB_ID);
        form.setMediaType(MEDIA_TYPE);
        form.setPosterPath(POSTER);
        form.setImmersion(Immersion.GOOD);
        form.setStory(Story.CONVINCING);
        form.setEmotions(Set.of(Emotion.FUNNY));
        form.setTaste(Taste.MATCH);
        form.setRating(new BigDecimal("4.5"));
        Long id = watchRecordService.create(form.toCommand(userId)).getId();
        entityManager.flush();
        entityManager.clear();
        return id;
    }
}
