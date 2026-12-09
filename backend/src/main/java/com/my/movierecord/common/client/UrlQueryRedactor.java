package com.my.movierecord.common.client;

import java.net.URI;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 외부 API 호출 실패를 예외 메시지·로그로 남길 때 요청 URL 의 사용자 정보·쿼리 문자열·fragment 를 지운다.
 *
 * <p>외부 API 중에는 요청 값을 쿼리 문자열로 보내는 것이 있으므로, 예외 메시지와 cause 체인에는
 * scheme·host·port·path 까지만 남긴다.
 *
 * <p>한계: path 와 path 안의 matrix 파라미터({@code ;k=v})는 그대로 남긴다. 문자열 속 URL 은
 * {@code scheme://} 로 시작하는 것만 찾으며(scheme 은 32자까지), 공백·따옴표·{@code <>} 에서 끝난 것으로 본다.
 */
public final class UrlQueryRedactor {

    /**
     * 문자열 속 URL. 1: {@code scheme://}, 2: 사용자 정보+host+path, 3: 쿼리·fragment(없을 수 있음).
     * 소유 수량자와, 다음 {@code ://}·다음 {@code scheme://} 앞에서 멈추는 조건으로 입력 길이에 선형으로 동작한다.
     * (다음 scheme 앞에서 멈춰야 path 안에 들어 있는 다른 URL 의 쿼리도 따로 지울 수 있다.)
     */
    private static final Pattern URL = Pattern.compile(
            "(?<![A-Za-z0-9+.\\-])([A-Za-z][A-Za-z0-9+.\\-]{0,31}://)"
                    + "((?:(?!://)(?!(?<![A-Za-z0-9+.\\-])[A-Za-z][A-Za-z0-9+.\\-]{0,31}://)[^\\s?#\"'<>])*+)"
                    + "([?#][^\\s\"'<>]*+)?");

    /** 이보다 긴 문자열은 잘라서 다룬다. 예외 메시지로는 충분한 길이다. */
    static final int MAX_TEXT_LENGTH = 4096;
    static final String TRUNCATED_MARK = "...(truncated)";

    static final int MAX_CAUSE_DEPTH = 16;
    static final int MAX_REDACTED_THROWABLES = 64;
    static final String OMITTED_MESSAGE = "(나머지 cause 생략)";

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

    /**
     * 문자열 안의 모든 URL 에서 사용자 정보·쿼리 문자열·fragment 를 지운다.
     * {@value #MAX_TEXT_LENGTH}자를 넘는 입력은 잘라내고 끝에 {@value #TRUNCATED_MARK} 를 붙인다.
     */
    public static String stripQueries(String text) {
        if (text == null) {
            return null;
        }
        boolean truncated = text.length() > MAX_TEXT_LENGTH;
        String input = truncated ? text.substring(0, MAX_TEXT_LENGTH) : text;
        String stripped = stripWithoutLimit(input);
        return truncated ? stripped + TRUNCATED_MARK : stripped;
    }

    /** 길이 상한 없이 URL 을 정리한다. 패턴이 선형으로 동작하는지 확인하는 테스트용. */
    static String stripWithoutLimit(String input) {
        return URL.matcher(input).replaceAll(UrlQueryRedactor::schemeHostPath);
    }

    private static String schemeHostPath(MatchResult m) {
        String rest = m.group(2);
        int slash = rest.indexOf('/');
        int at = (slash == -1 ? rest : rest.substring(0, slash)).lastIndexOf('@');
        return Matcher.quoteReplacement(m.group(1) + rest.substring(at + 1));
    }

    /**
     * 예외와 그 cause·suppressed 를, 메시지의 URL 을 정리한 사본으로 바꾼다.
     * 사본 메시지는 {@code 원래타입: 정리된메시지} 이고 스택트레이스는 원래 것을 그대로 쓴다.
     * 순환 참조는 끊고, 깊이·개수가 상한을 넘으면 그 아래는 {@value #OMITTED_MESSAGE} 하나로 대신한다.
     */
    public static Throwable redact(Throwable original) {
        return new Redaction().copy(original, 0);
    }

    private static final class Redaction {

        private final Map<Throwable, Boolean> visited = new IdentityHashMap<>();

        Throwable copy(Throwable original, int depth) {
            if (original == null || visited.containsKey(original)) {
                return null;
            }
            if (depth >= MAX_CAUSE_DEPTH || visited.size() >= MAX_REDACTED_THROWABLES) {
                return new RedactedException(OMITTED_MESSAGE, null, false);
            }
            visited.put(original, Boolean.TRUE);

            String message = original.getMessage();
            String redactedMessage = original.getClass().getName()
                    + (message == null ? "" : ": " + stripQueries(message));
            Throwable cause = copy(original.getCause(), depth + 1);
            RedactedException copy = new RedactedException(redactedMessage, cause, true);
            copy.setStackTrace(original.getStackTrace());
            for (Throwable suppressed : original.getSuppressed()) {
                Throwable redacted = copy(suppressed, depth + 1);
                if (redacted != null) {
                    copy.addSuppressed(redacted);
                }
            }
            return copy;
        }
    }

    /**
     * URL 을 정리한 예외 사본. 로거는 {@code 클래스이름: getMessage()} 로 찍으므로 원래 타입 이름은
     * 메시지 앞에 넣고, {@link #toString()} 은 타입 이름이 두 번 나오지 않게 메시지만 돌려준다.
     */
    static final class RedactedException extends RuntimeException {

        RedactedException(String message, Throwable cause, boolean writableStackTrace) {
            super(message, cause, true, writableStackTrace);
        }

        @Override
        public String toString() {
            return getMessage();
        }
    }
}
