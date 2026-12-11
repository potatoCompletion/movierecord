package com.my.movierecord.common.api;

import java.util.regex.Pattern;

/** TMDB 가 주는 날짜 문자열을 API 의 날짜 표기(yyyy-MM-dd)로 맞춘다. TMDB 는 값이 없으면 빈 문자열을 주기도 한다. */
public final class TmdbDates {

    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private TmdbDates() {
    }

    /** yyyy-MM-dd 형식이면 그대로, 비었거나 형식이 다르면 null. */
    public static String isoDateOrNull(String value) {
        return value != null && ISO_DATE.matcher(value).matches() ? value : null;
    }
}
