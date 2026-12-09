package com.my.movierecord.person.service;

import com.my.movierecord.tmdb.dto.TmdbPersonDetail;
import java.util.List;

final class PersonDetailFixtures {

    private PersonDetailFixtures() {
    }

    static TmdbPersonDetail person(long id) {
        return new TmdbPersonDetail(id, "인물 " + id, "/p.jpg", "https://image.tmdb.org/t/p/w342/p.jpg",
                "소개", "1963-12-18", "Acting",
                List.of(new TmdbPersonDetail.FilmographyItem(550L, "movie", "파이트 클럽", "1999",
                                "/f.jpg", "https://image.tmdb.org/t/p/w185/f.jpg"),
                        new TmdbPersonDetail.FilmographyItem(1399L, "tv", null, null, null, null)));
    }
}
