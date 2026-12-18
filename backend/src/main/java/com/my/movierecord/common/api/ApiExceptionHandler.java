package com.my.movierecord.common.api;

import com.my.movierecord.admin.exception.InvalidStatusTransitionException;
import com.my.movierecord.admin.exception.SelfSuspensionException;
import com.my.movierecord.admin.exception.UserNotFoundException;
import com.my.movierecord.auth.exception.NicknameAlreadyExistsException;
import com.my.movierecord.auth.exception.AdminWithdrawalException;
import com.my.movierecord.auth.exception.UserAlreadyExistsException;
import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.common.exception.ExternalApiTransientException;
import com.my.movierecord.record.exception.RecordAccessDeniedException;
import com.my.movierecord.record.exception.RecordNotFoundException;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * {@code /api/**} JSON 컨트롤러 전용 오류 응답. 본문은 RFC 9457 {@link ProblemDetail}에 기계 판독용 {@code code}를
 * 더한 형태로, {@code api/openapi.yaml}의 {@code Problem} 스키마와 같다.
 *
 * <p>범위는 {@link ApiController}가 붙은 컨트롤러로 한정하고, 우선순위를 높여 같은 예외를 다루는
 * {@code GlobalExceptionHandler}보다 먼저 고르게 한다. 그 밖의 오류(핸들러를 고르기 전의 오류, 로그아웃 대체 경로처럼
 * {@code @ApiController}가 아닌 컨트롤러의 예외)는 {@code GlobalExceptionHandler}가 상태별 고정 문구의 {@code Problem}으로 응답한다.
 *
 * <p>{@code detail}에는 고정 문구만 넣고 예외 메시지는 로그에만 남긴다.
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(annotations = ApiController.class)
public class ApiExceptionHandler {

    /** 레이트리밋·벌크헤드 포화는 금방 풀리므로 짧게 안내한다. */
    static final long SHORT_RETRY_AFTER_SECONDS = 1;

    private static final String DETAIL_UNAVAILABLE = "일시적으로 외부 서비스를 이용할 수 없습니다. 잠시 후 다시 시도해주세요.";

    private static final String DETAIL_EXTERNAL_ERROR = "외부 서비스에서 정보를 가져오지 못했습니다. 잠시 후 다시 시도해주세요.";

    /** 웹 슬라이스 테스트처럼 resilience4j 자동 구성이 없는 컨텍스트에서도 뜨도록 선택 의존성으로 받는다. */
    private final ObjectProvider<CircuitBreakerRegistry> circuitBreakerRegistry;

    public ApiExceptionHandler(ObjectProvider<CircuitBreakerRegistry> circuitBreakerRegistry) {
        this.circuitBreakerRegistry = circuitBreakerRegistry;
    }

    @ExceptionHandler(ContentNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(ContentNotFoundException ex, HttpServletRequest request) {
        log.warn("404 Not Found at {}: {}", request.getRequestURI(), ex.toString());
        return notFound();
    }

    /**
     * 재시도해도 같은 외부 API 4xx 또는 쓸 수 없는 응답(상태 없음). 외부 API의 404만 "대상 없음"(404)이고, 그 밖(401·403,
     * 필수 값이 빠진 응답 등)은 우리 쪽 키·권한·요청이나 업스트림 문제라 클라이언트가 고칠 수 없으므로 502로 응답한다.
     *
     * <p>예외 메시지에는 요청 URI가 들어 있어 외부 API에 따라 쿼리의 키가 섞일 수 있다. 로그에는 API 이름과 상태만 남긴다.
     */
    @ExceptionHandler(ExternalApiClientException.class)
    public ResponseEntity<ProblemDetail> handleExternalClientError(ExternalApiClientException ex,
                                                                   HttpServletRequest request) {
        Integer upstreamStatus = ex.getStatus();
        if (upstreamStatus != null && upstreamStatus == HttpStatus.NOT_FOUND.value()) {
            log.warn("404 Not Found at {}: {} API returned HTTP 404", request.getRequestURI(), ex.getApiName());
            return notFound();
        }
        log.error("502 Bad Gateway at {}: {} API returned {}", request.getRequestURI(), ex.getApiName(),
                upstreamStatus == null ? "an invalid response" : "HTTP " + upstreamStatus);
        return problem(HttpStatus.BAD_GATEWAY, ApiErrorCode.EXTERNAL_ERROR, DETAIL_EXTERNAL_ERROR, null);
    }

    /** 경로·쿼리 값 형식 오류, 범위·길이 제약 위반, 필수 쿼리 파라미터 누락(예: {@code GET /api/search}에 {@code q} 없음). */
    @ExceptionHandler({MethodArgumentTypeMismatchException.class, HandlerMethodValidationException.class,
            MissingServletRequestParameterException.class})
    public ResponseEntity<ProblemDetail> handleInvalidParameter(Exception ex, HttpServletRequest request) {
        log.warn("400 Bad Request at {}: {}", request.getRequestURI(), ex.toString());
        return invalidParameter();
    }

    /**
     * 메서드 검증 위반. 생성된 인터페이스는 클래스에 {@code @Validated}가 붙어 경로·쿼리 값 위반이 이 예외로 온다(400).
     *
     * <p>반환값 위반은 클라이언트가 고칠 수 없는 서버 결함이라 500 으로 응답하고, 위반 내용은 로그에만 남긴다. 지금 생성된
     * 인터페이스의 반환 타입 {@code @Valid ResponseEntity<...>}는 {@code ResponseEntity} 안까지 내려가지 않아 응답 본문이
     * 검증되지 않는다({@code ApiResponseValidationTest}). 생성기 버전이나 옵션이 바뀌어 반환값 검증이 돌기 시작해도
     * 응답 결함이 400 {@code INVALID_PARAMETER}로 바뀌어 나가지 않게 하려는 방어다.
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException ex,
                                                                   HttpServletRequest request) {
        if (hasReturnValueViolation(ex)) {
            log.error("500 Internal Server Error at {}: response violates its schema: {}", request.getRequestURI(),
                    ex.getMessage());
            return problem(HttpStatus.INTERNAL_SERVER_ERROR, ApiErrorCode.INTERNAL_ERROR, "서버 오류가 발생했습니다.", null);
        }
        log.warn("400 Bad Request at {}: {}", request.getRequestURI(), ex.toString());
        return invalidParameter();
    }

    static boolean hasReturnValueViolation(ConstraintViolationException ex) {
        if (ex.getConstraintViolations() == null) {
            return false;
        }
        for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
            for (Path.Node node : violation.getPropertyPath()) {
                if (node.getKind() == ElementKind.RETURN_VALUE) {
                    return true;
                }
            }
        }
        return false;
    }

    private static ResponseEntity<ProblemDetail> invalidParameter() {
        return problem(HttpStatus.BAD_REQUEST, ApiErrorCode.INVALID_PARAMETER, "요청 값이 올바르지 않습니다.", null);
    }

    /** 생성된 인터페이스의 {@code @Valid} 요청 본문 검증 실패 → 400, 필드별 오류 목록. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleInvalidBody(MethodArgumentNotValidException ex,
                                                           HttpServletRequest request) {
        log.warn("400 Bad Request (validation) at {}: {} field error(s)", request.getRequestURI(),
                ex.getBindingResult().getFieldErrorCount());
        List<ApiProblems.FieldViolation> errors = ApiProblems.violationsOf(ex.getBindingResult());
        return ResponseEntity.badRequest().body(ApiProblems.validationFailed(errors));
    }

    @ExceptionHandler(FieldValidationException.class)
    public ResponseEntity<ProblemDetail> handleFieldValidation(FieldValidationException ex, HttpServletRequest request) {
        log.warn("400 Bad Request (validation) at {}: {}", request.getRequestURI(), ex.getMessage());
        return ResponseEntity.badRequest().body(ApiProblems.validationFailed(ex.getErrors()));
    }

    /** JSON 문법 오류나 타입이 맞지 않는 본문 → 400. 본문 내용은 로그에 남기지 않는다(비밀번호가 들어 있을 수 있다). */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadableBody(HttpMessageNotReadableException ex,
                                                              HttpServletRequest request) {
        log.warn("400 Bad Request (unreadable body) at {}", request.getRequestURI());
        return problem(HttpStatus.BAD_REQUEST, ApiErrorCode.VALIDATION_FAILED, "요청 본문을 읽을 수 없습니다.", null);
    }

    /**
     * 로그인 처리 중 서버 쪽 장애(사용자 조회 중 DB 오류 등). 자격 증명 실패가 아니므로 401 로 가리지 않고 500 으로 응답한다.
     * {@code AuthenticationException}의 하위 타입이라 아래 처리기보다 이 처리기가 먼저 고른다(더 구체적인 타입).
     */
    @ExceptionHandler(InternalAuthenticationServiceException.class)
    public ResponseEntity<ProblemDetail> handleAuthenticationServiceError(InternalAuthenticationServiceException ex,
                                                                          HttpServletRequest request) {
        log.error("500 Internal Server Error (authentication service) at {}", request.getRequestURI(), ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, ApiErrorCode.INTERNAL_ERROR, "서버 오류가 발생했습니다.", null);
    }

    /**
     * 로그인 실패. 잠김(이용 정지) → 비활성(승인 대기) → 그 밖의 실패 순으로 고른다. 상태 예외는 비밀번호 검증 이후에만 나오므로
     * ({@code FormLoginAuthenticationConfig}) 비밀번호를 모르면 계정 유무·상태와 관계없이 항상 401 {@code INVALID_CREDENTIALS}다.
     */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ProblemDetail> handleAuthentication(AuthenticationException ex, HttpServletRequest request) {
        log.warn("Login failed at {}: {}", request.getRequestURI(), ex.getClass().getSimpleName());
        if (ex instanceof LockedException) {
            return problem(HttpStatus.FORBIDDEN, ApiErrorCode.ACCOUNT_SUSPENDED, "이용이 정지된 계정입니다.", null);
        }
        if (ex instanceof DisabledException) {
            return problem(HttpStatus.FORBIDDEN, ApiErrorCode.ACCOUNT_PENDING, "관리자 승인을 기다리는 계정입니다.", null);
        }
        return problem(HttpStatus.UNAUTHORIZED, ApiErrorCode.INVALID_CREDENTIALS, "아이디 또는 비밀번호가 올바르지 않습니다.",
                null);
    }

    /**
     * 컨트롤러·서비스가 던진 접근 거부 → 403 {@code FORBIDDEN}. 보안 필터 단계의 거부
     * ({@code ApiAccessDeniedHandler})와 같은 코드·문구다. 이 처리기가 없으면 아래 {@code Exception} 처리기가 골라져 500 이 된다.
     * 필터 단계의 거부(인가 규칙·CSRF)는 MVC 까지 오지 않으므로 이 처리기와 겹치지 않는다.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        log.warn("403 Forbidden at {}: {}", request.getRequestURI(), ex.getClass().getSimpleName());
        return problem(HttpStatus.FORBIDDEN, ApiErrorCode.FORBIDDEN, "접근 권한이 없습니다.", null);
    }

    /** 남의 감상 기록 수정·삭제 → 403 {@code RECORD_FORBIDDEN}. 위 처리기보다 구체적인 타입이라 이 처리기가 골라진다. */
    @ExceptionHandler(RecordAccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleRecordForbidden(RecordAccessDeniedException ex,
                                                               HttpServletRequest request) {
        log.warn("403 Forbidden at {}: {}", request.getRequestURI(), ex.getMessage());
        return problem(HttpStatus.FORBIDDEN, ApiErrorCode.RECORD_FORBIDDEN, "본인의 감상평만 수정하거나 삭제할 수 있습니다.", null);
    }

    @ExceptionHandler(RecordNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleRecordNotFound(RecordNotFoundException ex, HttpServletRequest request) {
        log.warn("404 Not Found at {}: {}", request.getRequestURI(), ex.getMessage());
        return problem(HttpStatus.NOT_FOUND, ApiErrorCode.RECORD_NOT_FOUND, "감상평을 찾을 수 없습니다.", null);
    }

    @ExceptionHandler(UserAlreadyExistsException.class)
    public ResponseEntity<ProblemDetail> handleUsernameTaken(UserAlreadyExistsException ex, HttpServletRequest request) {
        log.warn("409 Conflict at {}: username taken", request.getRequestURI());
        return problem(HttpStatus.CONFLICT, ApiErrorCode.USERNAME_TAKEN, "이미 사용 중인 아이디입니다.", null);
    }

    @ExceptionHandler(AdminWithdrawalException.class)
    public ResponseEntity<ProblemDetail> handleAdminWithdrawal(AdminWithdrawalException ex, HttpServletRequest request) {
        log.warn("409 Conflict at {}: {}", request.getRequestURI(), ex.getMessage());
        return problem(HttpStatus.CONFLICT, ApiErrorCode.CANNOT_WITHDRAW_ADMIN,
                "관리자 계정은 탈퇴할 수 없습니다. 관리자 권한을 먼저 넘겨주세요.", null);
    }

    @ExceptionHandler(NicknameAlreadyExistsException.class)
    public ResponseEntity<ProblemDetail> handleNicknameTaken(NicknameAlreadyExistsException ex,
                                                             HttpServletRequest request) {
        log.warn("409 Conflict at {}: nickname taken", request.getRequestURI());
        return problem(HttpStatus.CONFLICT, ApiErrorCode.NICKNAME_TAKEN, "이미 사용 중인 닉네임입니다.", null);
    }

    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleUserNotFound(UserNotFoundException ex, HttpServletRequest request) {
        log.warn("404 Not Found at {}: {}", request.getRequestURI(), ex.getMessage());
        return problem(HttpStatus.NOT_FOUND, ApiErrorCode.USER_NOT_FOUND, "회원을 찾을 수 없습니다.", null);
    }

    @ExceptionHandler(InvalidStatusTransitionException.class)
    public ResponseEntity<ProblemDetail> handleInvalidStatusTransition(InvalidStatusTransitionException ex,
                                                                        HttpServletRequest request) {
        log.warn("409 Conflict at {}: {}", request.getRequestURI(), ex.getMessage());
        return problem(HttpStatus.CONFLICT, ApiErrorCode.INVALID_STATUS_TRANSITION,
                "회원의 상태가 바뀌어 처리할 수 없습니다. 목록을 새로 확인해주세요.", null);
    }

    @ExceptionHandler(SelfSuspensionException.class)
    public ResponseEntity<ProblemDetail> handleSelfSuspension(SelfSuspensionException ex, HttpServletRequest request) {
        log.warn("409 Conflict at {}: {}", request.getRequestURI(), ex.getMessage());
        return problem(HttpStatus.CONFLICT, ApiErrorCode.CANNOT_SUSPEND_SELF, "본인 계정은 이용 정지할 수 없습니다.", null);
    }

    @ExceptionHandler(UnauthenticatedException.class)
    public ResponseEntity<ProblemDetail> handleUnauthenticated(UnauthenticatedException ex,
                                                               HttpServletRequest request) {
        log.warn("401 Unauthorized at {}: {}", request.getRequestURI(), ex.getMessage());
        return problem(HttpStatus.UNAUTHORIZED, ApiErrorCode.UNAUTHENTICATED, "로그인이 필요합니다.", null);
    }

    /** 서킷 오픈 → 503. Retry-After 는 해당 서킷브레이커의 open 대기 시간 설정에서 읽는다. */
    @ExceptionHandler(CallNotPermittedException.class)
    public ResponseEntity<ProblemDetail> handleCircuitOpen(CallNotPermittedException ex, HttpServletRequest request) {
        log.error("503 Service Unavailable (circuit open) at {}: {}", request.getRequestURI(), ex.toString());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, ApiErrorCode.EXTERNAL_UNAVAILABLE, DETAIL_UNAVAILABLE,
                openStateWaitSeconds(ex.getCausingCircuitBreakerName()).orElse(null));
    }

    /** 레이트리밋·벌크헤드 포화 → 503, 짧은 Retry-After. */
    @ExceptionHandler({RequestNotPermitted.class, BulkheadFullException.class})
    public ResponseEntity<ProblemDetail> handleThrottled(Exception ex, HttpServletRequest request) {
        log.error("503 Service Unavailable (throttled) at {}: {}", request.getRequestURI(), ex.toString());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, ApiErrorCode.EXTERNAL_UNAVAILABLE, DETAIL_UNAVAILABLE,
                SHORT_RETRY_AFTER_SECONDS);
    }

    /** 외부 API 일시 장애(재시도 소진)·전송 오류(타임아웃) → 503. 언제 회복될지 모르므로 Retry-After 는 생략한다. */
    @ExceptionHandler({ExternalApiTransientException.class, ResourceAccessException.class})
    public ResponseEntity<ProblemDetail> handleServiceUnavailable(Exception ex, HttpServletRequest request) {
        log.error("503 Service Unavailable at {}: {}", request.getRequestURI(), ex.toString());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, ApiErrorCode.EXTERNAL_UNAVAILABLE, DETAIL_UNAVAILABLE, null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("500 Internal Server Error at {}", request.getRequestURI(), ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, ApiErrorCode.INTERNAL_ERROR, "서버 오류가 발생했습니다.", null);
    }

    private Optional<Long> openStateWaitSeconds(String circuitBreakerName) {
        CircuitBreakerRegistry registry = circuitBreakerRegistry.getIfAvailable();
        if (registry == null || circuitBreakerName == null) {
            return Optional.empty();
        }
        return registry.find(circuitBreakerName)
                .map(CircuitBreaker::getCircuitBreakerConfig)
                .map(config -> config.getWaitIntervalFunctionInOpenState().apply(1))
                .map(millis -> Math.max(1, (millis + 999) / 1000));
    }

    private static ResponseEntity<ProblemDetail> notFound() {
        return problem(HttpStatus.NOT_FOUND, ApiErrorCode.CONTENT_NOT_FOUND, "요청한 정보를 찾을 수 없습니다.", null);
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, ApiErrorCode code, String detail,
                                                         Long retryAfterSeconds) {
        ProblemDetail body = ApiProblems.of(status, code, detail);
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status);
        if (retryAfterSeconds != null) {
            builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        }
        return builder.body(body);
    }
}
