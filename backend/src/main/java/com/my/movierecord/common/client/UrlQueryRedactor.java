package com.my.movierecord.common.client;

import java.net.URI;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 외부 API 호출 실패를 예외 메시지·로그로 남길 때 요청 URL 의 쿼리 문자열을 지운다.
 *
 * <p>외부 API 중에는 요청 값을 쿼리 문자열로 보내는 것이 있으므로, 예외 메시지와 cause 체인에는
 * scheme·host·port·path 까지만 남긴다.
 */
public final class UrlQueryRedactor {

    /** {@code scheme://...} 형태의 URL 에서 {@code ?} 또는 {@code #} 뒤를 찾는다. */
    private static final Pattern URL_QUERY = Pattern.compile(
            "(\\b[a-zA-Z][a-zA-Z0-9+.-]*://[^\\s?#\"'<>]*)[?#][^\\s\"'<>]*");

    private static final int MAX_CAUSE_DEPTH = 16;

    private UrlQueryRedactor() {
    }

    /** scheme://host[:port]/path 만 남긴다. 사용자 정보·쿼리·fragment 는 버린다. */
    public static String withoutQuery(URI uri) {
        if (uri == null) {
            return "<unknown>";
        }
        if (uri.getScheme() == null || uri.getHost() == null) {
            String path = uri.getRawPath();
            return path == null || path.isEmpty() ? "<unknown>" : path;
        }
        StringBuilder sb = new StringBuilder()
                .append(uri.getScheme()).append("://").append(uri.getHost());
        if (uri.getPort() != -1) {
            sb.append(':').append(uri.getPort());
        }
        String path = uri.getRawPath();
        if (path != null) {
            sb.append(path);
        }
        return sb.toString();
    }

    /** 문자열 안의 모든 URL 에서 쿼리 문자열과 fragment 를 지운다. */
    public static String stripQueries(String text) {
        if (text == null) {
            return null;
        }
        return URL_QUERY.matcher(text).replaceAll("$1");
    }

    /**
     * 예외와 그 cause 체인을, 메시지의 URL 쿼리를 지운 사본으로 바꾼다.
     * 원래 예외 타입 이름과 스택트레이스는 남겨 원인 추적은 그대로 할 수 있다.
     */
    public static Throwable redact(Throwable original) {
        return redact(original, new IdentityHashMap<>(), 0);
    }

    private static Throwable redact(Throwable original, Map<Throwable, Throwable> seen, int depth) {
        if (original == null || depth >= MAX_CAUSE_DEPTH) {
            return null;
        }
        Throwable done = seen.get(original);
        if (done != null) {
            return done;
        }
        RedactedException copy = new RedactedException(
                original.getClass().getName(), stripQueries(original.getMessage()));
        seen.put(original, copy);
        copy.setStackTrace(original.getStackTrace());
        Throwable cause = original.getCause();
        if (cause != null && cause != original) {
            copy.initCause(redact(cause, seen, depth + 1));
        }
        return copy;
    }

    /** 원래 예외 타입 이름을 그대로 보여 주는, 쿼리를 지운 예외 사본. */
    static final class RedactedException extends RuntimeException {

        private final String originalType;

        RedactedException(String originalType, String message) {
            super(message);
            this.originalType = originalType;
        }

        @Override
        public String toString() {
            String message = getMessage();
            return message == null ? originalType : originalType + ": " + message;
        }
    }
}
