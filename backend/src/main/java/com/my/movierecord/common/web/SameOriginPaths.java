package com.my.movierecord.common.web;

import java.util.regex.Pattern;

/**
 * 리다이렉트 대상으로 써도 되는 같은 오리진 경로 판별(open redirect 방지).
 *
 * <p>{@code /}로 시작하고, 두 번째 문자가 {@code /}·{@code \}가 아니며({@code //host}, {@code /\host}는 브라우저가 다른 호스트로
 * 해석한다), 공백·제어 문자·백슬래시가 없어야 한다(브라우저는 URL 의 탭·줄바꿈을 지우므로 {@code /\t/host}도 {@code //host}가 된다).
 * 스킴({@code https:}, {@code javascript:})은 {@code /}로 시작하지 않으므로 걸러진다.
 *
 * <p>SPA 로그인 화면(frontend 의 {@code safeNextPath})도 같은 규칙으로 {@code next} 를 다시 검사한다.
 */
public final class SameOriginPaths {

    /** Bean Validation {@code @Pattern}에 쓰는 정규식. */
    public static final String REGEX = "^/(?![/\\\\])[^\\s\\\\\\p{Cntrl}]*$";

    private static final Pattern PATTERN = Pattern.compile(REGEX);

    private SameOriginPaths() {
    }

    public static boolean isSameOriginPath(String value) {
        return value != null && PATTERN.matcher(value).matches();
    }
}
