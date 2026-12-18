package com.my.movierecord.common.api;

import com.my.movierecord.common.exception.ExternalApiTransientException;
import com.my.movierecord.common.exception.GlobalExceptionHandler;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import tools.jackson.databind.json.JsonMapper;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 두 어드바이스가 함께 등록돼도 {@link ApiExceptionHandler}(최우선)는 {@link ApiController}에만 적용되고,
 * 그 밖의 컨트롤러(로그아웃 대체 경로 같은 {@code @Controller})는 {@link GlobalExceptionHandler}를 받는지 검증한다.
 */
class ApiExceptionHandlerScopeTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("circuitBreakerRegistry", CircuitBreakerRegistry.ofDefaults());
        mockMvc = MockMvcBuilders
                .standaloneSetup(new PlainController(), new SampleApiController())
                .setControllerAdvice(new GlobalExceptionHandler(JsonMapper.builder().build()),
                        new ApiExceptionHandler(beans.getBeanProvider(CircuitBreakerRegistry.class)))
                .build();
    }

    @Test
    void ApiController는_예외별_Problem_본문() throws Exception {
        mockMvc.perform(get("/api/sample/boom"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("EXTERNAL_UNAVAILABLE"));
    }

    @Test
    void 경로변수_변환_실패_ApiController는_400_Problem() throws Exception {
        mockMvc.perform(get("/api/sample/items/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    /** ApiController 가 아니면 예외별 분류 없이 500 이다(본문 형식은 같은 Problem). */
    @Test
    void ApiController가_아닌_컨트롤러는_GlobalExceptionHandler의_500_Problem() throws Exception {
        mockMvc.perform(get("/plain/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }

    private static ExternalApiTransientException down() {
        return new ExternalApiTransientException("tmdb", 503, "down");
    }

    @Controller
    static class PlainController {
        @GetMapping("/plain/boom")
        String boom() {
            throw down();
        }
    }

    @ApiController
    static class SampleApiController {
        @GetMapping("/api/sample/boom")
        String boom() {
            throw down();
        }

        @GetMapping("/api/sample/items/{id}")
        String item(@PathVariable Long id) {
            return "ok";
        }
    }
}
