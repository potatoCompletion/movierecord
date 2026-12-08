package com.my.movierecord.booking.service;

import com.my.movierecord.booking.dto.CinemaMovie;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class CinemaMovieMatcherTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "어벤져스: 둠스데이|어벤져스 둠스데이",
            "듄: 파트 3|듄 파트3",
            "극장판 마법소녀 마도카 마기카 ＜발푸르기스의 회천＞|극장판 마법소녀 마도카 마기카 <발푸르기스의 회천>",
            "Avatar: Fire and Ash|avatar fire and ash"})
    void 공백_문장부호_전각문자_대소문자는_무시한다(String cinemaTitle, String tmdbTitle) {
        List<CinemaMovie> movies = List.of(new CinemaMovie("100", cinemaTitle));

        assertThat(CinemaMovieMatcher.findCode(movies, List.of(tmdbTitle))).contains("100");
    }

    @Test
    void 숫자가_다른_시리즈는_매칭하지_않는다() {
        List<CinemaMovie> movies = List.of(new CinemaMovie("2", "듄: 파트2"), new CinemaMovie("3", "듄: 파트 3"));

        assertThat(CinemaMovieMatcher.findCode(movies, List.of("듄: 파트 3"))).contains("3");
    }

    @Test
    void 원제로도_매칭한다() {
        List<CinemaMovie> movies = List.of(new CinemaMovie("7", "Wicked"));

        assertThat(CinemaMovieMatcher.findCode(movies, List.of("위키드", "Wicked"))).contains("7");
    }

    @Test
    void 일치하는_영화가_없거나_제목이_비어있으면_빈_결과다() {
        List<CinemaMovie> movies = List.of(new CinemaMovie("1", "다른 영화"));

        assertThat(CinemaMovieMatcher.findCode(movies, List.of("없는 영화"))).isEmpty();
        assertThat(CinemaMovieMatcher.findCode(movies, Arrays.asList(null, " ", ":"))).isEmpty();
        assertThat(CinemaMovieMatcher.findCode(List.of(), List.of("다른 영화"))).isEmpty();
    }

    @Test
    void 숫자가_아닌_코드는_URL에_넣지_않도록_버린다() {
        List<CinemaMovie> movies = List.of(new CinemaMovie("AD", "광고"), new CinemaMovie("12&x=1", "광고"));

        assertThat(CinemaMovieMatcher.findCode(movies, List.of("광고"))).isEmpty();
    }
}
