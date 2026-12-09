package com.my.movierecord.web;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 서버 렌더링 화면의 모든 로그아웃 폼은 {@code data-api-logout}을 달아야 한다. 이 속성이 있어야 {@code /js/logout.js}가
 * {@code POST /api/auth/logout}을 불러 리프레시 토큰을 서버에서 폐기한다(리프레시 쿠키는 {@code /auth/logout}으로 오지 않는다).
 */
class LogoutFormTemplateTest {

    private static final Path TEMPLATES = Path.of("src/main/resources/templates");
    /** {@code <form ...>} 여는 태그 전체(여러 줄 속성 포함). */
    private static final Pattern FORM_TAG = Pattern.compile("<form\\b[^>]*>", Pattern.DOTALL);

    @Test
    void 로그아웃_폼은_모두_API_로그아웃을_쓴다() throws IOException {
        List<String> logoutForms = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        try (Stream<Path> files = Files.walk(TEMPLATES)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".html")).toList()) {
                Matcher matcher = FORM_TAG.matcher(Files.readString(file));
                while (matcher.find()) {
                    String tag = matcher.group();
                    if (!tag.contains("/auth/logout}")) {
                        continue;
                    }
                    logoutForms.add(file.toString());
                    if (!tag.contains("data-api-logout=@{/api/auth/logout}")) {
                        missing.add(file + ": " + tag);
                    }
                }
            }
        }

        assertThat(logoutForms).as("로그아웃 폼(헤더, 마이페이지 사이드 메뉴)").hasSizeGreaterThanOrEqualTo(2);
        assertThat(missing).as("data-api-logout 이 없는 로그아웃 폼").isEmpty();
    }
}
