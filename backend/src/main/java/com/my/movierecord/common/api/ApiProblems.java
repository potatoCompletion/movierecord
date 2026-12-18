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
 * <p>MVC 컨트롤러 단계({@link ApiExceptionHandler}), 보안 필터 단계(미인증·접근 거부·CSRF 실패), 핸들러 밖 오류
 * ({@code GlobalExceptionHandler}, {@code ProblemErrorController})가 같은 형식을 쓰도록 한곳에 둔다. 필터 단계와 핸들러 밖 오류는
 * 메시지 컨버터를 거치지 않으므로(요청의 {@code Accept}로 고를 형식이 없어도 쓸 수 있게) {@link #write}가 직접 직렬화한다.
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
        write(response, objectMapper, status, code, detail, request.getRequestURI());
    }

    /**
     * 상태 코드만 아는 오류(핸들러를 고르기 전에 나는 오류, 서블릿 컨테이너의 오류 디스패치)를 상태별 고정 문구로 쓴다.
     * 예외 메시지·스택은 싣지 않는다. 오류 상태가 아니거나(4xx·5xx 밖) 모르는 값이면 500 으로 쓴다.
     *
     * @param instance 원래 요청 경로. 오류 디스패치에서는 {@code request.getRequestURI()}가 오류 경로라 따로 받는다.
     */
    public static void writeForStatus(HttpServletResponse response, ObjectMapper objectMapper, int status,
                                      String instance) throws IOException {
        HttpStatus resolved = HttpStatus.resolve(status);
        if (resolved == null || !(resolved.is4xxClientError() || resolved.is5xxServerError())) {
            resolved = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        switch (resolved) {
            case UNAUTHORIZED -> write(response, objectMapper, resolved, ApiErrorCode.UNAUTHENTICATED,
                    "로그인이 필요합니다.", instance);
            case FORBIDDEN -> write(response, objectMapper, resolved, ApiErrorCode.FORBIDDEN,
                    "접근 권한이 없습니다.", instance);
            case NOT_FOUND -> write(response, objectMapper, resolved, ApiErrorCode.NOT_FOUND,
                    "요청한 리소스를 찾을 수 없습니다.", instance);
            case METHOD_NOT_ALLOWED -> write(response, objectMapper, resolved, ApiErrorCode.METHOD_NOT_ALLOWED,
                    "허용되지 않는 HTTP 메서드입니다.", instance);
            case NOT_ACCEPTABLE -> write(response, objectMapper, resolved, ApiErrorCode.NOT_ACCEPTABLE,
                    "요청한 응답 형식을 지원하지 않습니다.", instance);
            case UNSUPPORTED_MEDIA_TYPE -> write(response, objectMapper, resolved, ApiErrorCode.UNSUPPORTED_MEDIA_TYPE,
                    "지원하지 않는 요청 형식입니다.", instance);
            default -> {
                if (resolved.is4xxClientError()) {
                    write(response, objectMapper, resolved, ApiErrorCode.INVALID_PARAMETER, "잘못된 요청입니다.", instance);
                } else {
                    write(response, objectMapper, resolved, ApiErrorCode.INTERNAL_ERROR, "서버 오류가 발생했습니다.",
                            instance);
                }
            }
        }
    }

    private static void write(HttpServletResponse response, ObjectMapper objectMapper, HttpStatus status,
                              ApiErrorCode code, String detail, String instance) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", status.getReasonPhrase());
        body.put("status", status.value());
        body.put("detail", detail);
        body.put("instance", instance);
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
