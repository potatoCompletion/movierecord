package com.my.movierecord.config;

import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 서버 렌더링 화면의 정적 파일(static/)이 브라우저에만 저장되고 쓸 때마다 Last-Modified 로 재검증되는지, 그 밖의 응답은
 * Spring Security 기본 no-store 그대로인지 확인한다. 전체 컨텍스트(실제 보안 필터 체인)로 돌려야 Spring Security 헤더와의
 * 관계를 볼 수 있다.
 *
 * <p>정적 응답에 실리는 쿠키도 보므로, {@code csrf()} 후처리기가 저장소를 바꿔 둔 컨텍스트를 이어 받지 않게 새로 시작한다
 * (docs/testing.md 의 CSRF 테스트 규칙).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class StaticResourceCacheHeadersTest {

    private static final String STATIC_CACHE_CONTROL = "no-cache, private";

    @Autowired
    MockMvc mockMvc;

    @ParameterizedTest
    @ValueSource(strings = {"/css/style.css", "/js/logout.js", "/images/tmdb-logo.svg"})
    void staticFilesAreRevalidatedOnEveryUse(String path) throws Exception {
        MvcResult result = mockMvc.perform(get(path))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, STATIC_CACHE_CONTROL))
                .andExpect(header().doesNotExist(HttpHeaders.PRAGMA))
                .andExpect(header().doesNotExist(HttpHeaders.EXPIRES))
                .andReturn();

        String lastModified = result.getResponse().getHeader(HttpHeaders.LAST_MODIFIED);
        assertThat(lastModified).isNotBlank();

        mockMvc.perform(get(path).header(HttpHeaders.IF_MODIFIED_SINCE, lastModified))
                .andExpect(status().isNotModified())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, STATIC_CACHE_CONTROL));
    }

    @Test
    void staticResponseCarryingCookieIsPrivate() throws Exception {
        MvcResult result = mockMvc.perform(get("/css/style.css"))
                .andExpect(status().isOk())
                .andReturn();

        List<String> setCookies = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        if (!setCookies.isEmpty()) {
            assertThat(result.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("private");
        }
    }

    @Test
    void missingStaticFileIsNotCached() throws Exception {
        MvcResult result = mockMvc.perform(get("/css/does-not-exist.css"))
                .andExpect(status().isNotFound())
                .andReturn();

        assertThat(result.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
    }

    @Test
    void apiResponsesKeepNoStore() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andReturn();

        assertThat(result.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
    }

    /** local 프로필(application-local.properties)의 덮어쓰기와 같은 값. 개발 중에는 정적 파일을 저장하지 않는다. */
    @Nested
    @TestPropertySource(properties = "spring.web.resources.cache.cachecontrol.no-store=true")
    class LocalProfileOverride {

        @Autowired
        MockMvc localMockMvc;

        @Test
        void staticFilesAreNotStored() throws Exception {
            MvcResult result = localMockMvc.perform(get("/css/style.css"))
                    .andExpect(status().isOk())
                    .andReturn();

            assertThat(result.getResponse().getHeader(HttpHeaders.CACHE_CONTROL))
                    .contains("no-store")
                    .doesNotContain("no-cache");
        }
    }
}
