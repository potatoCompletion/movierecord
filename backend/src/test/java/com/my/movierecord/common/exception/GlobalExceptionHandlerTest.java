package com.my.movierecord.common.exception;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON;
import static org.springframework.http.MediaType.TEXT_PLAIN;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * GlobalExceptionHandler 의 도메인/외부 API 예외 → HTTP 상태·뷰 매핑을 검증한다.
 * standalone MockMvc + setControllerAdvice 로 보안 필터의 개입 없이 어드바이스만 격리 검증한다.
 */
class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = JsonMapper.builder().build();
        mockMvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new GlobalExceptionHandler(objectMapper))
                .build();
    }

    /** 핸들러를 고르기 전에 나는 415 도 500 이 아니다. 화면 경로는 기존 형식(뷰), /api/** 는 Problem. */
    @Test
    void 지원하지_않는_Content_Type은_415_화면경로는_뷰() throws Exception {
        mockMvc.perform(post("/boom/json-only").contentType(TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(view().name("error/500"));
    }

    @Test
    void 지원하지_않는_Content_Type은_415_API경로는_Problem() throws Exception {
        mockMvc.perform(post("/api/boom/json-only").contentType(TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void 엔티티_미조회는_404_뷰() throws Exception {
        mockMvc.perform(get("/boom/entity-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"));
    }

    @Test
    void 외부API_404는_404_뷰() throws Exception {
        mockMvc.perform(get("/boom/api-client/404"))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"));
    }

    /** 외부 API의 401·403 등은 대상이 없는 것이 아니라 우리 쪽 키·권한이나 업스트림 문제다. /api/** 와 같이 502. */
    @ParameterizedTest
    @ValueSource(strings = {"401", "403", "400"})
    void 외부API_404가_아닌_4xx는_502_외부서비스오류_뷰(String upstreamStatus) throws Exception {
        mockMvc.perform(get("/boom/api-client/" + upstreamStatus))
                .andExpect(status().isBadGateway())
                .andExpect(view().name("error/502"));
    }

    /** 키·권한 문제(401·403)만 운영자가 고쳐야 하는 ERROR 이고, 그 밖의 4xx·쓸 수 없는 응답은 WARN 이다. 응답은 모두 502. */
    @ParameterizedTest
    @CsvSource({"401, ERROR", "403, ERROR", "400, WARN", "422, WARN"})
    void 외부API_4xx_로그_수준은_키_권한_문제만_ERROR(int upstreamStatus, String expectedLevel) throws Exception {
        ListAppender<ILoggingEvent> appender = attachAppender();
        try {
            mockMvc.perform(get("/boom/api-client/" + upstreamStatus)).andExpect(status().isBadGateway());
        } finally {
            detachAppender(appender);
        }

        assertThat(appender.list).singleElement()
                .extracting(event -> event.getLevel().toString())
                .isEqualTo(expectedLevel);
    }

    @Test
    void 외부API_쓸수없는_응답은_WARN_로그() throws Exception {
        ListAppender<ILoggingEvent> appender = attachAppender();
        try {
            mockMvc.perform(get("/boom/api-invalid")).andExpect(status().isBadGateway());
        } finally {
            detachAppender(appender);
        }

        assertThat(appender.list).singleElement().extracting(ILoggingEvent::getLevel).isEqualTo(Level.WARN);
    }

    /** 경로 변수를 숫자로 바꿀 수 없으면(문자·소수·Long 범위 초과) 그 주소의 자원은 없다: 500 이 아니라 404 화면. */
    @ParameterizedTest
    @ValueSource(strings = {"abc", "1.5", "99999999999999999999"})
    void 경로변수_변환_실패는_404_뷰_WARN_로그_스택트레이스_없음(String rawId) throws Exception {
        ListAppender<ILoggingEvent> appender = attachAppender();
        try {
            mockMvc.perform(get("/boom/items/" + rawId))
                    .andExpect(status().isNotFound())
                    .andExpect(view().name("error/404"));
        } finally {
            detachAppender(appender);
        }

        assertThat(appender.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getThrowableProxy()).isNull();
            assertThat(event.getFormattedMessage()).contains("'id'", "Long")
                    .doesNotContain("NumberFormatException", "Failed to convert");
        });
    }

    @Test
    void 경로변수_변환_실패_REST_요청은_404_JSON() throws Exception {
        mockMvc.perform(get("/boom/items/abc").accept(APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(404));
    }

    /** 요청 파라미터는 자원 주소가 아니므로 변환 실패는 404 가 아니라 400 이다. */
    @Test
    void 요청파라미터_변환_실패는_400_뷰_WARN_로그() throws Exception {
        ListAppender<ILoggingEvent> appender = attachAppender();
        try {
            mockMvc.perform(get("/boom/items").param("page", "abc"))
                    .andExpect(status().isBadRequest())
                    .andExpect(view().name("error/500"));
        } finally {
            detachAppender(appender);
        }

        assertThat(appender.list).singleElement().extracting(ILoggingEvent::getLevel).isEqualTo(Level.WARN);
    }

    private static ListAppender<ILoggingEvent> attachAppender() {
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        handlerLogger().addAppender(appender);
        return appender;
    }

    private static void detachAppender(ListAppender<ILoggingEvent> appender) {
        handlerLogger().detachAppender(appender);
        appender.stop();
    }

    private static Logger handlerLogger() {
        return (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
    }

    @Test
    void 외부API_쓸수없는_응답은_502_뷰() throws Exception {
        mockMvc.perform(get("/boom/api-invalid"))
                .andExpect(status().isBadGateway())
                .andExpect(view().name("error/502"));
    }

    @Test
    void 외부API_404가_아닌_4xx_REST_요청은_502_JSON() throws Exception {
        mockMvc.perform(get("/boom/api-client/401").accept(APPLICATION_JSON))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502));
    }

    @Test
    void 잘못된_인자는_400() throws Exception {
        mockMvc.perform(get("/boom/illegal-arg"))
                .andExpect(status().isBadRequest())
                .andExpect(view().name("error/500"));
    }

    @Test
    void 접근거부는_403() throws Exception {
        mockMvc.perform(get("/boom/access-denied"))
                .andExpect(status().isForbidden())
                .andExpect(view().name("error/500"));
    }

    @Test
    void 외부API_일시장애는_503_뷰() throws Exception {
        mockMvc.perform(get("/boom/api-transient"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(view().name("error/503"));
    }

    @Test
    void 전송오류_타임아웃은_503_뷰() throws Exception {
        mockMvc.perform(get("/boom/resource-access"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(view().name("error/503"));
    }

    @Test
    void REST_요청은_JSON_에러_바디로_응답() throws Exception {
        mockMvc.perform(get("/boom/api-transient").accept(APPLICATION_JSON))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").exists())
                .andExpect(jsonPath("$.path").value("/boom/api-transient"));
    }

    @Controller
    static class ThrowingController {

        @PostMapping(value = {"/boom/json-only", "/api/boom/json-only"}, consumes = "application/json")
        String jsonOnly() {
            return "ok";
        }

        @GetMapping("/boom/items/{id}")
        String item(@PathVariable Long id) {
            return "ok";
        }

        @GetMapping("/boom/items")
        String items(@RequestParam(defaultValue = "0") int page) {
            return "ok";
        }

        @GetMapping("/boom/entity-not-found")
        String entityNotFound() {
            throw new EntityNotFoundException("not found");
        }

        @GetMapping("/boom/api-client/{upstreamStatus}")
        String apiClient(@PathVariable int upstreamStatus) {
            throw new ExternalApiClientException("tmdb", upstreamStatus, "client error");
        }

        @GetMapping("/boom/api-invalid")
        String apiInvalid() {
            throw new ExternalApiClientException("tmdb", null, "invalid response");
        }

        @GetMapping("/boom/illegal-arg")
        String illegalArg() {
            throw new IllegalArgumentException("bad arg");
        }

        @GetMapping("/boom/access-denied")
        String accessDenied() {
            throw new AccessDeniedException("denied");
        }

        @GetMapping("/boom/api-transient")
        String apiTransient() {
            throw new ExternalApiTransientException("tmdb", 503, "service down");
        }

        @GetMapping("/boom/resource-access")
        String resourceAccess() {
            throw new ResourceAccessException("read timeout");
        }
    }
}
