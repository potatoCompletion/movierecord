package com.my.movierecord.tmdb.image;

import java.util.regex.Pattern;

/**
 * TMDB 이미지 경로(포스터·백드롭·프로필) 형식 검사.
 *
 * <p>TMDB 는 이미지 경로를 {@code /8Gxv8gSFCU0XGDykEGv7zR1n2ua.jpg} 처럼 선행 슬래시 + 영숫자 파일명 + 확장자로 내려준다.
 * 이 형식에 맞는 값만 이미지 경로로 취급한다. 선행 슬래시는 없어도 된다({@link TmdbImageUrlProvider} 가 붙인다).
 */
public final class TmdbImagePath {

    /** 경로 전체가 맞아야 하는 정규식(앵커 없음: {@code @Pattern} 과 {@link java.util.regex.Matcher#matches()} 가 전체 일치를 본다). */
    public static final String REGEX = "/?[A-Za-z0-9_-]+\\.(jpg|jpeg|png|webp|svg)";

    /** {@code content.poster_path} 컬럼 길이와 같다. */
    public static final int MAX_LENGTH = 255;

    private static final Pattern PATTERN = Pattern.compile(REGEX);

    private TmdbImagePath() {
    }

    /** null·빈 값·형식에 맞지 않는 값은 false. */
    public static boolean isValid(String path) {
        return path != null && path.length() <= MAX_LENGTH && PATTERN.matcher(path).matches();
    }

    /** 형식에 맞으면 그대로, 아니면 null(포스터 없음). */
    public static String orNull(String path) {
        return isValid(path) ? path : null;
    }
}
