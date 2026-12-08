package com.my.movierecord.common.api;

import com.my.movierecord.api.generated.api.PersonApi;
import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.common.exception.ExternalApiTransientException;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * {@code /api/**} JSON 컨트롤러 전용 오류 응답. 본문은 RFC 9457 {@link ProblemDetail}에 기계 판독용 {@code code}를
 * 더한 형태로, {@code api/openapi.yaml}의 {@code Problem} 스키마와 같다.
 *
 * <p>범위는 생성된 API 인터페이스를 구현한 컨트롤러로 한정하고({@code assignableTypes}), 우선순위를 높여
 * 같은 예외를 다루는 {@code GlobalExceptionHandler}보다 먼저 고르게 한다. Thymeleaf 페이지 컨트롤러는 이 클래스의
 * 대상이 아니므로 기존 오류 페이지 동작은 그대로다. 태그(인터페이스)가 늘면 {@code assignableTypes}에 추가한다.
 *
 * <p>{@code detail}에는 고정 문구만 넣고 예외 메시지는 로그에만 남긴다.
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = {PersonApi.class})
public class ApiExceptionHandler {

    /** resilience4j 서킷브레이커 기본 open 대기 시간(10s)과 맞춘다. */
    static final String RETRY_AFTER_SECONDS = "10";

    @ExceptionHandler({ContentNotFoundException.class, ExternalApiClientException.class})
    public ResponseEntity<ProblemDetail> handleNotFound(Exception ex, HttpServletRequest request) {
        log.warn("404 Not Found at {}: {}", request.getRequestURI(), ex.toString());
        return problem(HttpStatus.NOT_FOUND, ApiErrorCode.CONTENT_NOT_FOUND, "요청한 정보를 찾을 수 없습니다.");
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, HandlerMethodValidationException.class,
            ConstraintViolationException.class})
    public ResponseEntity<ProblemDetail> handleInvalidParameter(Exception ex, HttpServletRequest request) {
        log.warn("400 Bad Request at {}: {}", request.getRequestURI(), ex.toString());
        return problem(HttpStatus.BAD_REQUEST, ApiErrorCode.INVALID_PARAMETER, "요청 값이 올바르지 않습니다.");
    }

    /** 외부 API 일시 장애(재시도 소진)·전송 오류(타임아웃)·서킷 오픈·레이트리밋·벌크헤드 포화 → 503. */
    @ExceptionHandler({ExternalApiTransientException.class, ResourceAccessException.class,
            CallNotPermittedException.class, RequestNotPermitted.class, BulkheadFullException.class})
    public ResponseEntity<ProblemDetail> handleServiceUnavailable(Exception ex, HttpServletRequest request) {
        log.error("503 Service Unavailable at {}: {}", request.getRequestURI(), ex.toString());
        ResponseEntity<ProblemDetail> response = problem(HttpStatus.SERVICE_UNAVAILABLE,
                ApiErrorCode.EXTERNAL_UNAVAILABLE, "일시적으로 외부 서비스를 이용할 수 없습니다. 잠시 후 다시 시도해주세요.");
        return ResponseEntity.status(response.getStatusCode())
                .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
                .body(response.getBody());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("500 Internal Server Error at {}", request.getRequestURI(), ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, ApiErrorCode.INTERNAL_ERROR, "서버 오류가 발생했습니다.");
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, ApiErrorCode code, String detail) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setProperty("code", code.name());
        return ResponseEntity.status(status).body(body);
    }
}
