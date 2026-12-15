package com.my.movierecord.kobis.dto;

import com.my.movierecord.movie.domain.ContentMediaTypes;
import com.my.movierecord.tmdb.dto.TmdbSearchItem;
import com.my.movierecord.tmdb.image.PosterSize;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;

public record BoxOfficeItemDto(int rank, String movieNm, String posterUrl, Long audiAcc,
                               Long tmdbId, String mediaType) {

    /**
     * @param match KOBIS 영화명으로 찾은 TMDB 영화. 못 찾았으면 null 이고, 그때는 포스터·링크(tmdbId) 없이 순위만 보인다.
     */
    public static BoxOfficeItemDto of(KobisMovieItem item, TmdbSearchItem match, TmdbImageUrlProvider images) {
        Long tmdbId = match != null ? match.id() : null;
        String mediaType = match != null ? ContentMediaTypes.MOVIE : null;
        return new BoxOfficeItemDto(
                Integer.parseInt(item.rank()),
                item.movieNm(),
                match != null ? images.poster(match.posterPath(), PosterSize.W342) : null,
                Long.parseLong(item.audiAcc().replace(",", "")),
                tmdbId,
                mediaType);
    }
}
