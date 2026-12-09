package com.my.movierecord.common.web;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class SameOriginPathsTest {

    @ParameterizedTest
    @ValueSource(strings = {"/", "/records", "/records/new?tmdbId=1&mediaType=movie", "/my-page#stats",
            "/auth/login?disabled", "/search?q=a%2Fb", "/search?q=/../x", "/.well-known-ish", "/records/..x"})
    void 같은_오리진_경로는_받는다(String value) {
        assertThat(SameOriginPaths.isSameOriginPath(value)).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"records", "https://evil.example", "javascript:alert(1)", "//evil.example", "/\\evil.example",
            "/a b", "/a\tb", "/a\\b",
            // 점 세그먼트: 브라우저가 정리하면 //host 가 될 수 있다.
            "/.//evil.example", "/..//evil.example", "/records/..//evil.example/x", "/./x", "/x/.", "/x/..",
            "/x/..?q=1", "/x/.#a",
            // 퍼센트 인코딩된 점·슬래시·백슬래시(경로 부분)
            "/%2e//evil.example", "/%2E%2E//evil.example", "/%2f%2fevil.example", "/x%2F/y", "/%5cevil.example"})
    void 다른_오리진으로_바뀔_수_있는_값은_거절한다(String value) {
        assertThat(SameOriginPaths.isSameOriginPath(value)).isFalse();
    }
}
