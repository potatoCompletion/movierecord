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
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * 두 어드바이스가 함께 등록돼도 {@link ApiExceptionHandler}(최우선)는 {@link ApiController}에만 적용되고,
 * 페이지 컨트롤러와 기존 JSON 컨트롤러는 {@link GlobalExceptionHandler}의 기존 동작을 그대로 받는지 검증한다.
 */
class ApiExceptionHandlerScopeTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("circuitBreakerRegistry", CircuitBreakerRegistry.ofDefaults());
        mockMvc = MockMvcBuilders
                .standaloneSetup(new PageController(), new LegacyJsonController(), new SampleApiController())
                .setControllerAdvice(new GlobalExceptionHandler(JsonMapper.builder().build()),
                        new ApiExceptionHandler(beans.getBeanProvider(CircuitBreakerRegistry.class)))
                .build();
    }

    @Test
    void 페이지_컨트롤러는_기존_오류_뷰() throws Exception {
        mockMvc.perform(get("/page/boom"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(view().name("error/503"));
    }

    @Test
    void ApiController가_아닌_JSON_컨트롤러는_기존_JSON_본문() throws Exception {
        mockMvc.perform(get("/api/legacy/boom"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message").exists())
                .andExpect(jsonPath("$.code").doesNotExist());
    }

    @Test
    void ApiController는_Problem_본문() throws Exception {
        mockMvc.perform(get("/api/sample/boom"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("EXTERNAL_UNAVAILABLE"));
    }

    private static ExternalApiTransientException down() {
        return new ExternalApiTransientException("tmdb", 503, "down");
    }

    @Controller
    static class PageController {
        @GetMapping("/page/boom")
        String boom() {
            throw down();
        }
    }

    @RestController
    static class LegacyJsonController {
        @GetMapping("/api/legacy/boom")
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
    }
}
