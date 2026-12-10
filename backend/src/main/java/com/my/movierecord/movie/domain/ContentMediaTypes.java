package com.my.movierecord.movie.domain;

import java.util.Set;

/**
 * 콘텐츠 종류({@code content.media_type}) 값. TMDB 의 {@code movie}, {@code tv} 두 가지만 콘텐츠로 저장한다.
 *
 * <p>대소문자를 구분한다(화면 경로 {@code /movie/{id}}, {@code /tv/{id}} 와 같은 값이어야 한다).
 */
public final class ContentMediaTypes {

    public static final String MOVIE = "movie";
    public static final String TV = "tv";

    private static final Set<String> ALLOWED = Set.of(MOVIE, TV);

    private ContentMediaTypes() {
    }

    /** null·빈 값·허용되지 않은 값은 false. */
    public static boolean isValid(String mediaType) {
        return mediaType != null && ALLOWED.contains(mediaType);
    }

    /** 허용된 값이면 그대로, 아니면 null. 저장된 값을 화면 링크 등에 쓸 때 거른다. */
    public static String orNull(String mediaType) {
        return isValid(mediaType) ? mediaType : null;
    }
}
