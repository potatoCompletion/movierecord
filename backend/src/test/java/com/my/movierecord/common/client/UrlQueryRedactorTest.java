package com.my.movierecord.common.client;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UrlQueryRedactorTest {

    private static final String SECRET = "leak-check-secret-value";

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
    void redact는_cause_체인의_메시지에서_쿼리를_지우고_타입과_스택트레이스는_남긴다() {
        IOException root = new FileNotFoundException("http://a.example.test/x.json?key=" + SECRET);
        RuntimeException top = new IllegalStateException(
                "call failed for http://a.example.test/x.json?key=" + SECRET, root);

        Throwable redacted = UrlQueryRedactor.redact(top);

        assertThat(redacted.toString())
                .isEqualTo("java.lang.IllegalStateException: call failed for http://a.example.test/x.json");
        assertThat(redacted.getStackTrace()).isEqualTo(top.getStackTrace());
        assertThat(redacted.getCause()).isNotNull();
        assertThat(redacted.getCause().toString())
                .isEqualTo("java.io.FileNotFoundException: http://a.example.test/x.json");
        assertThat(stackTrace(redacted)).doesNotContain(SECRET).contains("FileNotFoundException");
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
}
