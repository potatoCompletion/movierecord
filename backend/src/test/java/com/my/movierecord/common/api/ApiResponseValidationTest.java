package com.my.movierecord.common.api;

import com.my.movierecord.api.generated.model.MovieDetail;
import com.my.movierecord.api.generated.model.MovieDetailResponse;
import com.my.movierecord.api.generated.model.MurabelSummary;
import com.my.movierecord.api.generated.model.SearchMediaType;
import com.my.movierecord.api.generated.model.SearchResultItem;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.content.api.ContentApiController;
import com.my.movierecord.content.service.ContentDetailApiService;
import com.my.movierecord.search.api.SearchApiController;
import com.my.movierecord.search.service.SearchService;
import com.my.movierecord.support.SecurityTestConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 생성된 API 인터페이스의 반환 타입 {@code @Valid ResponseEntity<...>}와 클래스의 {@code @Validated}가 응답 값을 검증하는지,
 * 검증이 돌더라도 응답 결함이 400 {@code INVALID_PARAMETER}로 나가지 않는지를 고정한다.
 *
 * <p>컨트롤러는 메서드 검증 프록시로 감싸지지만 {@code ResponseEntity}에는 제약도 값 추출기도 없어 본문까지 내려가지 않는다.
 * 그래서 스펙의 필수 값이 빠진 응답도 그대로 200 으로 나간다(응답 형태는 계약 테스트가 스펙과 대조해 지킨다). 반환값 위반이
 * 생기면 {@code ApiExceptionHandler}가 500 으로 바꾼다.
 */
@WebMvcTest({ContentApiController.class, SearchApiController.class})
@Import({SecurityConfig.class, SecurityTestConfig.class})
@ActiveProfiles("test")
class ApiResponseValidationTest {

    private static ValidatorFactory validatorFactory;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ContentApiController contentApiController;

    @MockitoBean
    ContentDetailApiService contentDetailApiService;

    @MockitoBean
    SearchService searchService;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    @BeforeAll
    static void createValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    @Test
    void 컨트롤러는_메서드_검증_프록시로_감싸진다() {
        assertThat(AopUtils.isAopProxy(contentApiController)).isTrue();
    }

    @Test
    void 필수_값이_빠진_상세_응답도_400_으로_바뀌지_않는다() throws Exception {
        given(contentDetailApiService.getMovie(1L)).willReturn(new MovieDetailResponse(
                new MovieDetail(1L, null, List.of()), List.of(), new MurabelSummary(0L), List.of()));

        mockMvc.perform(get("/api/movies/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.movie.title").doesNotExist());
    }

    @Test
    void 필수_값이_빠진_목록_응답도_400_으로_바뀌지_않는다() throws Exception {
        given(searchService.search("인셉션")).willReturn(List.of(new SearchResultItem(null, SearchMediaType.MOVIE)));

        mockMvc.perform(get("/api/search").param("q", "인셉션"))
                .andExpect(status().isOk());
    }

    @Test
    void 경로_값_위반은_여전히_400_INVALID_PARAMETER() throws Exception {
        mockMvc.perform(get("/api/movies/0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void 반환값_위반은_500_INTERNAL_ERROR_이고_내용을_노출하지_않는다() throws Exception {
        Method method = Sample.class.getDeclaredMethod("title");
        Set<ConstraintViolation<Sample>> violations = validator().forExecutables()
                .validateReturnValue(new Sample(), method, null);
        assertThat(violations).isNotEmpty();

        ResponseEntity<ProblemDetail> response = handler().handleConstraintViolation(
                new ConstraintViolationException(violations), new MockHttpServletRequest("GET", "/api/movies/1"));

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getProperties()).containsEntry("code", "INTERNAL_ERROR");
        assertThat(response.getBody().getDetail()).doesNotContain("title");
    }

    @Test
    void 매개변수_위반은_400_INVALID_PARAMETER() throws Exception {
        Method method = Sample.class.getDeclaredMethod("find", long.class);
        Set<ConstraintViolation<Sample>> violations = validator().forExecutables()
                .validateParameters(new Sample(), method, new Object[]{0L});
        assertThat(violations).isNotEmpty();

        ResponseEntity<ProblemDetail> response = handler().handleConstraintViolation(
                new ConstraintViolationException(violations), new MockHttpServletRequest("GET", "/api/movies/0"));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getProperties()).containsEntry("code", "INVALID_PARAMETER");
    }

    private static Validator validator() {
        return validatorFactory.getValidator();
    }

    private static ApiExceptionHandler handler() {
        return new ApiExceptionHandler(new StaticListableBeanFactory().getBeanProvider(CircuitBreakerRegistry.class));
    }

    static class Sample {
        @NotNull
        String title() {
            return null;
        }

        String find(@Min(1) long id) {
            return "x";
        }
    }
}
