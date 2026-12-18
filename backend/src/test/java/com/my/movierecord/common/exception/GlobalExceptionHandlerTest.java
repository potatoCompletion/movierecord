package com.my.movierecord.common.exception;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Controller;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON;
import static org.springframework.http.MediaType.TEXT_HTML;
import static org.springframework.http.MediaType.TEXT_PLAIN;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code ApiExceptionHandler}가 받지 않는 오류(핸들러를 고르기 전의 오류, {@code @ApiController}가 아닌 핸들러의 예외)가
 * 경로·{@code Accept}와 관계없이 상태별 고정 문구의 {@code Problem} JSON 인지, 본문에 예외 정보가 없는지 검증한다.
 * standalone MockMvc + setControllerAdvice 로 보안 필터의 개입 없이 어드바이스만 격리 검증한다.
 */
class GlobalExceptionHandlerTest {

    private static final String SECRET_DETAIL = "internal-detail-do-not-leak";

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new GlobalExceptionHandler(JsonMapper.builder().build()))
                .build();
    }

    /** 화면이 없으므로 HTML 을 원하는 요청도 오류 화면(뷰)이 아니라 Problem JSON 이다. */
    @ParameterizedTest
    @ValueSource(strings = {"/no-such-page", "/api/no-such-api", "/records/1/edit"})
    void 매핑이_없는_경로는_404_NOT_FOUND_Problem(String path) throws Exception {
        expectProblem(mockMvc.perform(get(path).accept(TEXT_HTML)), 404, "NOT_FOUND", path);
    }

    @Test
    void 받지_않는_메서드는_405_METHOD_NOT_ALLOWED_Problem과_Allow_헤더() throws Exception {
        expectProblem(mockMvc.perform(get("/boom/post-only")), 405, "METHOD_NOT_ALLOWED", "/boom/post-only")
                .andExpect(header().string(HttpHeaders.ALLOW, "POST"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/boom/json-only", "/api/boom/json-only"})
    void 지원하지_않는_Content_Type은_415_Problem(String path) throws Exception {
        expectProblem(mockMvc.perform(post(path).contentType(TEXT_PLAIN).content("x")),
                415, "UNSUPPORTED_MEDIA_TYPE", path);
    }

    @Test
    void 줄_수_없는_응답_형식은_406_Problem() throws Exception {
        expectProblem(mockMvc.perform(get("/boom/json-response").accept(TEXT_PLAIN)),
                406, "NOT_ACCEPTABLE", "/boom/json-response");
    }

    @Test
    void 필수_파라미터_누락은_400_INVALID_PARAMETER_Problem() throws Exception {
        expectProblem(mockMvc.perform(get("/boom/needs-param")), 400, "INVALID_PARAMETER", "/boom/needs-param");
    }

    /** 예상하지 못한 예외: 500 이고 본문에 예외 클래스·메시지가 없다. 스택은 로그(ERROR)에만 남는다. */
    @Test
    void 예상하지_못한_예외는_500_INTERNAL_ERROR이고_본문에_예외_정보가_없다() throws Exception {
        ListAppender<ILoggingEvent> appender = attachAppender();
        try {
            String body = expectProblem(mockMvc.perform(get("/boom/unexpected").accept(TEXT_HTML)),
                    500, "INTERNAL_ERROR", "/boom/unexpected")
                    .andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain(SECRET_DETAIL, "IllegalStateException", "Exception", "trace", "at com.");
        } finally {
            detachAppender(appender);
        }

        assertThat(appender.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getThrowableProxy()).isNotNull();
        });
    }

    /** Spring MVC 가 상태를 정한 오류(사용자 요청 탓)는 WARN 이고 스택을 남기지 않는다. */
    @Test
    void 상태가_정해진_오류는_WARN_로그_스택트레이스_없음() throws Exception {
        ListAppender<ILoggingEvent> appender = attachAppender();
        try {
            mockMvc.perform(get("/no-such-page")).andExpect(status().isNotFound());
        } finally {
            detachAppender(appender);
        }

        assertThat(appender.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    private static ResultActions expectProblem(ResultActions actions, int status, String code, String instance)
            throws Exception {
        return actions
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.detail").isString())
                .andExpect(jsonPath("$.instance").value(instance));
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

    @Controller
    static class ThrowingController {

        @PostMapping(value = {"/boom/json-only", "/api/boom/json-only"}, consumes = "application/json")
        @ResponseBody
        String jsonOnly() {
            return "ok";
        }

        @PostMapping("/boom/post-only")
        @ResponseBody
        String postOnly() {
            return "ok";
        }

        @GetMapping(value = "/boom/json-response", produces = "application/json")
        @ResponseBody
        String jsonResponse() {
            return "{}";
        }

        @GetMapping("/boom/needs-param")
        @ResponseBody
        String needsParam(@RequestParam String q) {
            return q;
        }

        @GetMapping("/boom/unexpected")
        String unexpected() {
            throw new IllegalStateException(SECRET_DETAIL);
        }
    }
}
