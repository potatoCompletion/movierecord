package com.my.movierecord.booking.dto;

/**
 * 영화관 체인 하나의 예매 가능한 영화. {@code code}는 그 체인 사이트 고유의 영화 번호다
 * (롯데시네마 RepresentationMovieCode, 메가박스 rpstMovieNo). TMDB·KOBIS 번호와는 무관하다.
 */
public record CinemaMovie(String code, String title) {}
