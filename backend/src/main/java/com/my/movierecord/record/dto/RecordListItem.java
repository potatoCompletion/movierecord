package com.my.movierecord.record.dto;

import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.enums.Emotion;
import com.my.movierecord.tmdb.image.PosterSize;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record RecordListItem(
        Long id,
        String title,
        LocalDate watchedDate,
        String thumbnailUrl,   // TMDB CDN 완성 URL (w342), posterPath 가 없거나 TMDB 경로 형식이 아니면 null
        BigDecimal rating,
        RecordDetail detail,
        List<Emotion> emotions
) {
    /** 누구나 보는 목록용({@link RecordDetail#from}). */
    public static RecordListItem from(WatchRecord wr, TmdbImageUrlProvider images) {
        return of(wr, images, RecordDetail.from(wr, images));
    }

    /** 작성자 본인만 보는 목록용({@link RecordDetail#forOwner}). */
    public static RecordListItem forOwner(WatchRecord wr, TmdbImageUrlProvider images) {
        return of(wr, images, RecordDetail.forOwner(wr, images));
    }

    private static RecordListItem of(WatchRecord wr, TmdbImageUrlProvider images, RecordDetail detail) {
        String thumbnailUrl = wr.getContent() != null
                ? images.poster(wr.getContent().getPosterPath(), PosterSize.W342)
                : null;
        List<Emotion> emotions = (wr.getEmotions() != null)
                ? wr.getEmotions().stream().toList()
                : List.of();
        return new RecordListItem(
                wr.getId(),
                wr.getTitle(),
                wr.getWatchedDate(),
                thumbnailUrl,
                wr.getRating(),
                detail,
                emotions
        );
    }
}
