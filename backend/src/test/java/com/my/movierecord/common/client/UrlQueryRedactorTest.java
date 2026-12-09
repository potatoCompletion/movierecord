package com.my.movierecord.common.client;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;

class UrlQueryRedactorTest {

    private static final String SECRET = "leak-check-secret-value";
    /** CI 머신이 느려도 흔들리지 않게 넉넉히 둔다. 선형 패턴은 20만 자를 수 ms~수십 ms 에 끝내고, 예전 패턴은 같은 입력에 수십 초가 걸린다. */
    private static final Duration LINEAR_TIME_LIMIT = Duration.ofSeconds(2);
    private static final int LONG_INPUT_LENGTH = 200_000;

    @Test
    void withoutQuery는_scheme_host_port_path만_남긴다() {
        URI uri = URI.create("https://user:pw@api.example.test:8443/v1/items/42?apikey=" + SECRET + "#frag");

        assertThat(UrlQueryRedactor.withoutQuery(uri)).isEqualTo("https://api.example.test:8443/v1/items/42");
    }

    @Test
    void withoutQuery는_기본_포트와_빈_경로도_처리한다() {
        assertThat(UrlQueryRedactor.withoutQuery(URI.create("http://api.example.test/?apikey=" + SECRET)))
                .isEqualTo("http://api.example.test/");
        assertThat(UrlQueryRedactor.withoutQuery(URI.create("http://api.example.test?apikey=" + SECRET)))
                .isEqualTo("http://api.example.test");
        assertThat(UrlQueryRedactor.withoutQuery(URI.create("/relative/path?apikey=" + SECRET)))
                .isEqualTo("/relative/path");
        assertThat(UrlQueryRedactor.withoutQuery(null)).isEqualTo("<unknown>");
    }

    @Test
    void stripQueries는_문장_속_모든_URL의_쿼리를_지운다() {
        String text = "Server returned HTTP response code: 500 for URL: http://a.example.test/x.json?key="
                + SECRET + "&targetDt=20260101 then \"https://b.example.test/y?token=" + SECRET + "\"";

        String stripped = UrlQueryRedactor.stripQueries(text);

        assertThat(stripped)
                .doesNotContain(SECRET)
                .contains("http://a.example.test/x.json then")
                .contains("\"https://b.example.test/y\"");
        assertThat(UrlQueryRedactor.stripQueries(null)).isNull();
        assertThat(UrlQueryRedactor.stripQueries("no url here ?a=b")).isEqualTo("no url here ?a=b");
    }

    @Test
    void stripQueries는_사용자_정보와_fragment도_지운다() {
        assertThat(UrlQueryRedactor.stripQueries("GET https://user:" + SECRET + "@api.example.test:8443/v1/x#" + SECRET))
                .isEqualTo("GET https://api.example.test:8443/v1/x");
        assertThat(UrlQueryRedactor.stripQueries("ftp://" + SECRET + "@files.example.test"))
                .isEqualTo("ftp://files.example.test");
        // path 안의 @ 는 사용자 정보가 아니다.
        assertThat(UrlQueryRedactor.stripQueries("https://api.example.test/users/@me?k=" + SECRET))
                .isEqualTo("https://api.example.test/users/@me");
    }

    @Test
    void stripQueries는_밑줄_뒤에_붙은_URL도_찾는다() {
        assertThat(UrlQueryRedactor.stripQueries("foo_http://api.example.test/x?apikey=" + SECRET))
                .isEqualTo("foo_http://api.example.test/x");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "503.http://api.example.test/p?key=",
            "x:-http://api.example.test/p?key=",
            "+http://api.example.test/p?key=",
            "1http://api.example.test/p?key=",
            "status=503,http://api.example.test/p?key=",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa://api.example.test/p?key=",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.http://api.example.test/p?key=",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa1http://api.example.test/p?key=",
            "http://api.example.test/p/://x?key=",
            "http://api.example.test/p/1://x?key=",
            "http://api.example.test/p/x?a=1#://y?key=",
            "://api.example.test/p?key=",
    })
    void stripQueries는_URL_앞뒤_경계가_특이해도_쿼리_값을_지운다(String prefix) {
        String text = "failed for " + prefix + SECRET + "&t=1 end";

        assertThat(UrlQueryRedactor.stripQueries(text))
                .doesNotContain(SECRET)
                .startsWith("failed for ")
                .endsWith(" end");
    }

    @Test
    void stripQueries는_경계가_특이한_URL도_host와_path는_남긴다() {
        assertThat(UrlQueryRedactor.stripQueries("503.http://api.example.test/p?key=" + SECRET))
                .isEqualTo("503.http://api.example.test/p");
        assertThat(UrlQueryRedactor.stripQueries("http://api.example.test/p/1://x?key=" + SECRET))
                .isEqualTo("http://api.example.test/p/1://x");
    }

    @Test
    void 형식이_깨진_사용자_정보는_일부가_남을_수_있다() {
        // 비밀번호에 인코딩되지 않은 ? 가 있으면 그 앞까지가 host 로 보인다(Javadoc 의 한계).
        assertThat(UrlQueryRedactor.stripQueries("http://user:pa?ss@api.example.test/p"))
                .isEqualTo("http://user:pa");
    }

    @Test
    void stripQueries는_path_안의_다른_URL_뒤_쿼리도_지운다() {
        assertThat(UrlQueryRedactor.stripQueries("http://a.example.test/r/http://b.example.test/y?k=" + SECRET))
                .doesNotContain(SECRET)
                .isEqualTo("http://a.example.test/r/http://b.example.test/y");
    }

    @Test
    void stripQueries는_path와_matrix_파라미터는_남긴다() {
        assertThat(UrlQueryRedactor.stripQueries("http://a.example.test/v1;jsessionid=abc/items/7?k=" + SECRET))
                .isEqualTo("http://a.example.test/v1;jsessionid=abc/items/7");
    }

    @Test
    void stripQueries는_상한보다_긴_입력을_잘라내고_표시한다() {
        String text = "x".repeat(UrlQueryRedactor.MAX_TEXT_LENGTH) + " http://a.example.test/?k=" + SECRET;

        String stripped = UrlQueryRedactor.stripQueries(text);

        assertThat(stripped)
                .hasSize(UrlQueryRedactor.MAX_TEXT_LENGTH + UrlQueryRedactor.TRUNCATED_MARK.length())
                .endsWith(UrlQueryRedactor.TRUNCATED_MARK)
                .doesNotContain(SECRET);
        assertThat(UrlQueryRedactor.stripQueries("y".repeat(UrlQueryRedactor.MAX_TEXT_LENGTH)))
                .doesNotEndWith(UrlQueryRedactor.TRUNCATED_MARK);
    }

    @Test
    void 패턴은_scheme_구분자가_반복되는_긴_입력에서도_선형으로_끝난다() {
        String input = "a://".repeat(LONG_INPUT_LENGTH / 4);

        String stripped = assertTimeout(LINEAR_TIME_LIMIT, () -> UrlQueryRedactor.stripWithoutLimit(input));

        assertThat(stripped).isEqualTo(input);
    }

    @Test
    void 패턴은_쿼리_없는_URL_조각이_반복되는_긴_입력에서도_선형으로_끝난다() {
        String input = "x://y".repeat(LONG_INPUT_LENGTH / 5);

        String stripped = assertTimeout(LINEAR_TIME_LIMIT, () -> UrlQueryRedactor.stripWithoutLimit(input));

        assertThat(stripped).isEqualTo(input);
    }

    @Test
    void 패턴은_host가_아주_긴_URL에서도_선형으로_끝난다() {
        String input = "http://" + "abcdefghij".repeat(LONG_INPUT_LENGTH / 10) + "/p?k=" + SECRET;

        String stripped = assertTimeout(LINEAR_TIME_LIMIT, () -> UrlQueryRedactor.stripWithoutLimit(input));

        assertThat(stripped).endsWith("/p").doesNotContain(SECRET);
    }

    @Test
    void 패턴은_scheme_없는_구분자가_반복되는_긴_입력에서도_선형으로_끝난다() {
        String input = "://".repeat(LONG_INPUT_LENGTH / 3);

        String stripped = assertTimeout(LINEAR_TIME_LIMIT, () -> UrlQueryRedactor.stripWithoutLimit(input));

        assertThat(stripped).isEqualTo(input);
    }

    @Test
    void 패턴은_숫자와_영문자가_번갈아_나오는_긴_입력에서도_선형으로_끝난다() {
        String bare = "1a".repeat(LONG_INPUT_LENGTH / 2);
        String inUrl = "http://h/" + "1a".repeat(LONG_INPUT_LENGTH / 2) + "?k=" + SECRET;

        assertThat(assertTimeout(LINEAR_TIME_LIMIT, () -> UrlQueryRedactor.stripWithoutLimit(bare)))
                .isEqualTo(bare);
        assertThat(assertTimeout(LINEAR_TIME_LIMIT, () -> UrlQueryRedactor.stripWithoutLimit(inUrl)))
                .doesNotContain(SECRET);
    }

    @Test
    void stripQueries는_아주_긴_입력도_상한까지만_다룬다() {
        String input = "a://".repeat(LONG_INPUT_LENGTH / 4) + "?k=" + SECRET;

        String stripped = assertTimeout(LINEAR_TIME_LIMIT, () -> UrlQueryRedactor.stripQueries(input));

        assertThat(stripped).endsWith(UrlQueryRedactor.TRUNCATED_MARK).doesNotContain(SECRET);
    }

    @Test
    void redact는_cause_체인의_메시지에서_쿼리를_지우고_타입과_스택트레이스는_남긴다() {
        IOException root = new FileNotFoundException("http://a.example.test/x.json?key=" + SECRET);
        RuntimeException top = new IllegalStateException(
                "call failed for http://a.example.test/x.json?key=" + SECRET, root);

        Throwable redacted = UrlQueryRedactor.redact(top);

        assertThat(redacted.getMessage())
                .isEqualTo("java.lang.IllegalStateException: call failed for http://a.example.test/x.json");
        assertThat(redacted.toString()).isEqualTo(redacted.getMessage());
        assertThat(redacted.getStackTrace()).isEqualTo(top.getStackTrace());
        assertThat(redacted.getCause()).isNotNull();
        assertThat(redacted.getCause().getMessage())
                .isEqualTo("java.io.FileNotFoundException: http://a.example.test/x.json");
        assertThat(stackTrace(redacted)).doesNotContain(SECRET).contains("FileNotFoundException");
    }

    @Test
    void redact_사본은_로거가_찍는_클래스이름_메시지_형식에도_원래_타입을_보인다() {
        Throwable redacted = UrlQueryRedactor.redact(new IOException("boom"));

        // logback ThrowableProxy 는 getClass().getName() + ": " + getMessage() 로 찍는다.
        String logged = redacted.getClass().getName() + ": " + redacted.getMessage();

        assertThat(logged).contains("java.io.IOException: boom");
        assertThat(redacted.toString()).isEqualTo("java.io.IOException: boom");
    }

    @Test
    void redact는_suppressed_예외도_정리해_복사한다() {
        IOException top = new IOException("outer");
        top.addSuppressed(new IllegalStateException("close failed for http://a.example.test/?k=" + SECRET));

        Throwable redacted = UrlQueryRedactor.redact(top);

        assertThat(redacted.getSuppressed()).hasSize(1);
        assertThat(redacted.getSuppressed()[0].getMessage())
                .isEqualTo("java.lang.IllegalStateException: close failed for http://a.example.test/");
        assertThat(stackTrace(redacted)).doesNotContain(SECRET).contains("Suppressed:");
    }

    @Test
    void redact는_순환_cause와_자기_자신을_suppressed로_가진_예외를_끊는다() {
        CyclicException a = new CyclicException("a http://a.example.test/?k=" + SECRET);
        CyclicException b = new CyclicException("b http://b.example.test/?k=" + SECRET);
        a.setCause(b);
        b.setCause(a);
        a.addSuppressed(b);

        Throwable redacted = UrlQueryRedactor.redact(a);

        assertThat(redacted.getCause()).isNotNull();
        assertThat(redacted.getCause().getCause()).isNull();
        assertThat(redacted.getSuppressed()).isEmpty();
        assertThat(stackTrace(redacted)).doesNotContain(SECRET);
    }

    @Test
    void redact는_깊이_상한을_넘는_cause를_생략_표시로_대신한다() {
        Throwable chain = new IOException("root http://a.example.test/?k=" + SECRET);
        for (int i = 0; i < UrlQueryRedactor.MAX_CAUSE_DEPTH + 10; i++) {
            chain = new RuntimeException("level " + i, chain);
        }

        Throwable redacted = UrlQueryRedactor.redact(chain);

        int depth = 1;
        Throwable last = redacted;
        while (last.getCause() != null) {
            last = last.getCause();
            depth++;
        }
        assertThat(depth).isEqualTo(UrlQueryRedactor.MAX_CAUSE_DEPTH + 1);
        assertThat(last.getMessage()).isEqualTo(UrlQueryRedactor.OMITTED_MESSAGE);
        assertThat(stackTrace(redacted)).doesNotContain(SECRET);
    }

    @Test
    void redact는_null과_메시지_없는_예외를_처리한다() {
        assertThat(UrlQueryRedactor.redact(null)).isNull();
        assertThat(UrlQueryRedactor.redact(new IOException()).toString()).isEqualTo("java.io.IOException");
    }

    static String stackTrace(Throwable t) {
        StringWriter out = new StringWriter();
        t.printStackTrace(new PrintWriter(out));
        return out.toString();
    }

    /** initCause 는 순환을 막으므로, 순환 cause 를 만들려고 getCause 를 바꿔 둔 예외. */
    static final class CyclicException extends RuntimeException {

        private Throwable cause;

        CyclicException(String message) {
            super(message);
        }

        void setCause(Throwable cause) {
            this.cause = cause;
        }

        @Override
        public synchronized Throwable getCause() {
            return cause;
        }
    }
}
