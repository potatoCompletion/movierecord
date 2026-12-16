package com.my.movierecord.common.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolation;
import java.io.IOException;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.validation.BindingResult;
import tools.jackson.databind.ObjectMapper;

/**
 * {@code Problem} 본문({@code api/openapi.yaml})을 만든다.
 *
 * <p>MVC 컨트롤러 단계({@link ApiExceptionHandler})와 보안 필터 단계(미인증·접근 거부·CSRF 실패)가 같은 형식을 쓰도록
 * 한곳에 둔다. 필터 단계는 메시지 컨버터를 거치지 않으므로 {@link #write}가 직접 직렬화한다.
 */
public final class ApiProblems {

    /** 필드 검증 오류 목록을 담는 확장 속성 이름. 스펙의 {@code Problem.errors}. */
    public static final String ERRORS = "errors";

    private ApiProblems() {
    }

    public static ProblemDetail of(HttpStatus status, ApiErrorCode code, String detail) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setProperty("code", code.name());
        return body;
    }

    public static ProblemDetail validationFailed(List<FieldViolation> errors) {
        ProblemDetail body = of(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, "입력값을 확인해주세요.");
        body.setProperty(ERRORS, errors.stream().map(FieldViolation::toMap).toList());
        return body;
    }

    /** 바인딩 결과의 필드 오류를 그대로 옮긴다. 메시지는 검증기가 만든 문구다. */
    public static List<FieldViolation> violationsOf(BindingResult bindingResult) {
        return bindingResult.getFieldErrors().stream()
                .map(error -> new FieldViolation(error.getField(),
                        error.getCode() == null ? "invalid" : error.getCode(),
                        error.getDefaultMessage() == null ? "올바르지 않은 값입니다." : error.getDefaultMessage()))
                .toList();
    }

    /** 폼 객체를 직접 검증한 결과를 옮긴다. 순서가 실행마다 달라지지 않게 필드·코드 순으로 정렬한다. */
    public static List<FieldViolation> violationsOf(Collection<? extends ConstraintViolation<?>> violations) {
        return violations.stream()
                .map(violation -> new FieldViolation(violation.getPropertyPath().toString(),
                        violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName(),
                        violation.getMessage()))
                .sorted(Comparator.comparing(FieldViolation::field).thenComparing(FieldViolation::code))
                .toList();
    }

    /** 보안 필터 단계에서 {@code application/problem+json} 응답을 쓴다. */
    public static void write(HttpServletRequest request, HttpServletResponse response, ObjectMapper objectMapper,
                             HttpStatus status, ApiErrorCode code, String detail) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", status.getReasonPhrase());
        body.put("status", status.value());
        body.put("detail", detail);
        body.put("instance", request.getRequestURI());
        body.put("code", code.name());
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }

    /** 스펙의 {@code FieldError}. {@code code}는 제약 이름(NotBlank, Size 등) 또는 {@code mismatch} 같은 고정 값이다. */
    public record FieldViolation(String field, String code, String message) {

        Map<String, String> toMap() {
            Map<String, String> map = new LinkedHashMap<>();
            map.put("field", field);
            map.put("code", code);
            map.put("message", message);
            return map;
        }
    }
}
