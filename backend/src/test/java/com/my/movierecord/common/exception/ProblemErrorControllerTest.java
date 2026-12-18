package com.my.movierecord.common.exception;

import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON;
import static org.springframework.http.MediaType.TEXT_HTML;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 서블릿 컨테이너의 오류 디스패치({@code /error})가 HTML 오류 화면이 아니라 상태별 고정 문구의 {@code Problem} JSON 을 주는지 본다.
 * MockMvc 는 오류 디스패치를 하지 않으므로 컨테이너가 넘기는 요청 속성을 직접 싣는다. 실제 컨테이너 왕복은
 * {@code ServerErrorResponseTest}가 본다.
 */
class ProblemErrorControllerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ProblemErrorController(JsonMapper.builder().build())).build();
    }

    @ParameterizedTest
    @CsvSource({
            "400, INVALID_PARAMETER", "401, UNAUTHENTICATED", "403, FORBIDDEN", "404, NOT_FOUND",
            "405, METHOD_NOT_ALLOWED", "413, INVALID_PARAMETER", "500, INTERNAL_ERROR", "503, INTERNAL_ERROR"})
    void 오류_디스패치는_상태별_Problem이고_instance는_원래_경로다(int status, String code) throws Exception {
        String body = mockMvc.perform(get("/error").accept(TEXT_HTML)
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, status)
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/oauth2/authorization/unknown")
                        .requestAttr(RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException("secret-detail"))
                        .requestAttr(RequestDispatcher.ERROR_MESSAGE, "secret-message"))
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.instance").value("/oauth2/authorization/unknown"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("secret-detail", "secret-message", "Exception", "Whitelabel", "trace");
    }

    /** 오류 디스패치가 아니라 /error 를 직접 부르면 그런 화면은 없다. */
    @Test
    void error_를_직접_부르면_404() throws Exception {
        mockMvc.perform(get("/error"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.instance").value("/error"));
    }

    @Test
    void 오류_상태가_아닌_값은_500으로_쓴다() throws Exception {
        mockMvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 200))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }
}
