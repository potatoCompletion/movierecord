package com.my.movierecord.config;

import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code /api} 밖의 핸들러 목록을 고정한다. {@code SecurityConfig}는 API 밖 경로를 모두 열어 두므로(화면이 없어 매핑이 없으면
 * 404), API 밖에 핸들러를 새로 두면 이 테스트가 실패한다. 그때는 보안 규칙에서 공개 여부를 정한 뒤 목록에 더한다.
 */
@SpringBootTest
@ActiveProfiles("test")
class NonApiMappingsTest {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    @Test
    void API_밖의_핸들러는_로그아웃_대체_경로와_오류_경로뿐이다() {
        Set<String> nonApi = new TreeSet<>();
        for (RequestMappingInfo info : handlerMapping.getHandlerMethods().keySet()) {
            for (String pattern : info.getPatternValues()) {
                if (!pattern.startsWith("/api/")) {
                    nonApi.add(info.getMethodsCondition().getMethods() + " " + pattern);
                }
            }
        }

        assertThat(nonApi).containsExactly("[POST] /auth/logout", "[] /error");
    }

    @Test
    void API_핸들러는_있다() {
        assertThat(handlerMapping.getHandlerMethods().keySet())
                .flatMap(RequestMappingInfo::getPatternValues)
                .anyMatch(pattern -> pattern.startsWith("/api/"));
    }
}
