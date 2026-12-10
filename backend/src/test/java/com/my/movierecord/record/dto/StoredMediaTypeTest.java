package com.my.movierecord.record.dto;

import com.my.movierecord.movie.domain.Content;
import com.my.movierecord.movie.domain.ContentMediaTypes;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.repository.TopRatingProjection;
import com.my.movierecord.support.WatchRecordFixture;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 이미 저장된 작품 종류(content.media_type)가 movie·tv 밖일 때 화면 링크·수정 폼에 쓰이지 않는지 본다.
 */
class StoredMediaTypeTest {

    @ParameterizedTest
    @ValueSource(strings = {"movie", "tv"})
    void 허용된_값은_그대로(String mediaType) {
        assertThat(ContentMediaTypes.isValid(mediaType)).isTrue();
        assertThat(ContentMediaTypes.orNull(mediaType)).isEqualTo(mediaType);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "Movie", "TV", "person", "https://example.com", "//example.com", "movie/1"})
    void 허용_밖의_값은_거부(String mediaType) {
        assertThat(ContentMediaTypes.isValid(mediaType)).isFalse();
        assertThat(ContentMediaTypes.orNull(mediaType)).isNull();
    }

    @Test
    void 홈_명화_항목은_허용_밖의_mediaType을_null로_바꾼다() {
        TopRatingItem item = TopRatingItem.from(projection("https://example.com"), new TmdbImageUrlProvider("https://image.tmdb.org/t/p"));

        assertThat(item.mediaType()).isNull();
        assertThat(item.tmdbId()).isEqualTo(10L);
    }

    @Test
    void 홈_명화_항목은_허용된_mediaType을_유지한다() {
        assertThat(TopRatingItem.from(projection("tv"), new TmdbImageUrlProvider("https://image.tmdb.org/t/p")).mediaType()).isEqualTo("tv");
    }

    @Test
    void 수정_폼은_허용_밖의_mediaType으로_저장된_작품을_옮기지_않는다() {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithContent(1L, "/abc.jpg");
        Content content = record.getContent();
        ReflectionTestUtils.setField(content.getId(), "mediaType", "Movie");

        RecordForm form = RecordForm.fromEntity(record);

        assertThat(form.getTmdbId()).isNull();
        assertThat(form.getMediaType()).isNull();
        assertThat(form.isContentSelectionValid()).isTrue();
    }

    @Test
    void 수정_폼은_허용된_mediaType의_작품을_옮긴다() {
        RecordForm form = RecordForm.fromEntity(WatchRecordFixture.createWatchRecordWithContent(1L, "/abc.jpg"));

        assertThat(form.getTmdbId()).isEqualTo(12345L);
        assertThat(form.getMediaType()).isEqualTo("movie");
    }

    private static TopRatingProjection projection(String mediaType) {
        return new TopRatingProjection() {
            public Long getTmdbId() { return 10L; }
            public String getMediaType() { return mediaType; }
            public String getTitle() { return "제목"; }
            public String getPosterPath() { return "/abc.jpg"; }
            public Double getAvgRating() { return 4.5; }
            public Long getReviewCount() { return 2L; }
        };
    }
}
