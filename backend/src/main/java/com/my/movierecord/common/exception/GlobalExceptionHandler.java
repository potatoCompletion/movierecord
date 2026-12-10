package com.my.movierecord.common.exception;

import com.my.movierecord.auth.exception.ExpiredRefreshTokenException;
import com.my.movierecord.auth.exception.InvalidRefreshTokenException;
import com.my.movierecord.common.api.ApiErrorCode;
import com.my.movierecord.common.api.ApiProblems;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import jakarta.persistence.EntityNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

@Slf4j
@ControllerAdvice
public class GlobalExceptionHandler {

    private static final String VIEW_404 = "error/404";
    private static final String VIEW_500 = "error/500";
    private static final String VIEW_502 = "error/502";
    private static final String VIEW_503 = "error/503";
    private static final int MAX_LOGGED_HEADER_LENGTH = 200;

    private final ObjectMapper objectMapper;

    public GlobalExceptionHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ModelAndView handle404(NoResourceFoundException ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        log.warn("404 Not Found: {}", request.getRequestURI());
        return render(request, response, HttpStatus.NOT_FOUND, VIEW_404,
                "요청한 리소스를 찾을 수 없습니다.");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ModelAndView handle405(HttpRequestMethodNotSupportedException ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        log.warn("405 Method Not Allowed: {} {}", request.getMethod(), request.getRequestURI());
        return render(request, response, HttpStatus.METHOD_NOT_ALLOWED, VIEW_404,
                "허용되지 않는 HTTP 메서드입니다.");
    }

    /**
     * 요청의 {@code Accept}로 줄 수 있는 형식이 없음 → 406. 핸들러를 고르기 전에 나므로 {@code ApiExceptionHandler} 범위 밖이다.
     * (예: 본문 없는 {@code /api/auth/*} 응답에 {@code Accept: application/json}만 보낸 경우.)
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ModelAndView handle406(HttpMediaTypeNotAcceptableException ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        log.warn("406 Not Acceptable: {} {} (Accept={})", request.getMethod(), request.getRequestURI(),
                truncateHeader(request.getHeader("Accept")));
        return renderMediaTypeError(request, response, HttpStatus.NOT_ACCEPTABLE, ApiErrorCode.NOT_ACCEPTABLE,
                "요청한 응답 형식을 지원하지 않습니다.");
    }

    /** 요청 본문의 {@code Content-Type}을 받지 않음 → 415. 406 과 같이 핸들러를 고르기 전에 난다. */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ModelAndView handle415(HttpMediaTypeNotSupportedException ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        log.warn("415 Unsupported Media Type: {} {} (Content-Type={})", request.getMethod(), request.getRequestURI(),
                truncateHeader(request.getContentType()));
        return renderMediaTypeError(request, response, HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                ApiErrorCode.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 요청 형식입니다.");
    }

    /** 도메인 엔티티 미조회 → 404. */
    @ExceptionHandler(EntityNotFoundException.class)
    public ModelAndView handleNotFound(EntityNotFoundException ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        log.warn("404 Not Found at {}: {}", request.getRequestURI(), ex.toString());
        return renderNotFound(request, response);
    }

    /**
     * 재시도해도 같은 외부 API 4xx 또는 쓸 수 없는 응답(상태 없음). {@code ApiExceptionHandler}와 같은 규칙이다:
     * 외부 API의 404만 "대상 없음"(404)이고, 그 밖(401·403, 필수 값이 빠진 응답 등)은 우리 쪽 키·권한·요청이나 업스트림
     * 문제라 502(외부 서비스 오류 화면)로 응답한다. 로그는 키·권한 문제(401·403)만 ERROR, 그 밖은 WARN 이다.
     *
     * <p>예외 메시지에는 요청 URI가 들어 있어 외부 API에 따라 쿼리의 키가 섞일 수 있다. 로그에는 API 이름과 상태만 남긴다.
     */
    @ExceptionHandler(ExternalApiClientException.class)
    public ModelAndView handleExternalClientError(ExternalApiClientException ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        Integer upstreamStatus = ex.getStatus();
        if (upstreamStatus != null && upstreamStatus == HttpStatus.NOT_FOUND.value()) {
            log.warn("404 Not Found at {}: {} API returned HTTP 404", request.getRequestURI(), ex.getApiName());
            return renderNotFound(request, response);
        }
        String upstream = upstreamStatus == null ? "an invalid response" : "HTTP " + upstreamStatus;
        if (isCredentialProblem(upstreamStatus)) {
            // 401·403 은 우리 쪽 API 키·권한 문제라 운영자가 고쳐야 한다.
            log.error("502 Bad Gateway at {}: {} API returned {}", request.getRequestURI(), ex.getApiName(), upstream);
        } else {
            log.warn("502 Bad Gateway at {}: {} API returned {}", request.getRequestURI(), ex.getApiName(), upstream);
        }
        return render(request, response, HttpStatus.BAD_GATEWAY, VIEW_502,
                "외부 서비스에서 정보를 가져오지 못했습니다. 잠시 후 다시 시도해주세요.");
    }

    private static boolean isCredentialProblem(Integer upstreamStatus) {
        return upstreamStatus != null
                && (upstreamStatus == HttpStatus.UNAUTHORIZED.value() || upstreamStatus == HttpStatus.FORBIDDEN.value());
    }

    private ModelAndView renderNotFound(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        return render(request, response, HttpStatus.NOT_FOUND, VIEW_404, "요청한 정보를 찾을 수 없습니다.");
    }

    /**
     * 컨트롤러 인자를 선언한 타입으로 바꿀 수 없음(예: {@code Long id} 자리에 숫자가 아닌 값·{@code Long} 범위를 넘는 값).
     * 경로 변수({@code @PathVariable})면 그 주소의 자원은 있을 수 없으므로 "없는 id"와 같게 404 화면, 요청 파라미터 등 그 밖의
     * 인자면 400 이다. {@code @ApiController}는 {@code ApiExceptionHandler}(최우선)가 먼저 400 {@code Problem}으로 처리한다.
     *
     * <p>사용자 입력이라 ERROR 가 아닌 WARN 으로, 스택트레이스·예외 메시지 없이 요청 URI 와 인자 이름·기대 타입만 남긴다.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ModelAndView handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        Class<?> requiredType = ex.getRequiredType();
        String expected = requiredType == null ? "unknown" : requiredType.getSimpleName();
        if (ex.getParameter().hasParameterAnnotation(PathVariable.class)) {
            log.warn("404 Not Found at {}: path variable '{}' is not a valid {}", request.getRequestURI(),
                    ex.getName(), expected);
            return renderNotFound(request, response);
        }
        log.warn("400 Bad Request at {}: parameter '{}' is not a valid {}", request.getRequestURI(), ex.getName(),
                expected);
        return render(request, response, HttpStatus.BAD_REQUEST, VIEW_500, "잘못된 요청입니다.");
    }

    /** 잘못된 인자/검증 실패 → 400. */
    @ExceptionHandler({IllegalArgumentException.class, MethodArgumentNotValidException.class,
            BindException.class})
    public ModelAndView handleBadRequest(Exception ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        log.warn("400 Bad Request at {}: {}", request.getRequestURI(), ex.toString());
        return render(request, response, HttpStatus.BAD_REQUEST, VIEW_500,
                "잘못된 요청입니다.");
    }

    /** 리프레시 토큰 무효/폐기(재사용 탐지)·만료 → 401. */
    @ExceptionHandler({InvalidRefreshTokenException.class, ExpiredRefreshTokenException.class})
    public ModelAndView handleUnauthorized(RuntimeException ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        log.warn("401 Unauthorized at {}: {}", request.getRequestURI(), ex.toString());
        return render(request, response, HttpStatus.UNAUTHORIZED, VIEW_500,
                "인증이 필요합니다. 다시 로그인해주세요.");
    }

    /** 접근 거부 → 403. */
    @ExceptionHandler(AccessDeniedException.class)
    public ModelAndView handleForbidden(AccessDeniedException ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        log.warn("403 Forbidden at {}: {}", request.getRequestURI(), ex.toString());
        return render(request, response, HttpStatus.FORBIDDEN, VIEW_500,
                "접근 권한이 없습니다.");
    }

    /** 외부 API 일시 장애(재시도 소진)·전송 오류(타임아웃)·서킷 오픈·레이트리밋·벌크헤드 포화 → 503. */
    @ExceptionHandler({ExternalApiTransientException.class, ResourceAccessException.class,
            CallNotPermittedException.class, RequestNotPermitted.class, BulkheadFullException.class})
    public ModelAndView handleServiceUnavailable(Exception ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        log.error("503 Service Unavailable at {}: {}", request.getRequestURI(), ex.toString());
        return render(request, response, HttpStatus.SERVICE_UNAVAILABLE, VIEW_503,
                "일시적으로 외부 서비스를 이용할 수 없습니다. 잠시 후 다시 시도해주세요.");
    }

    @ExceptionHandler(Exception.class)
    public ModelAndView handle500(Exception ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        log.error("500 Internal Server Error at {}", request.getRequestURI(), ex);
        return render(request, response, HttpStatus.INTERNAL_SERVER_ERROR, VIEW_500,
                "서버 오류가 발생했습니다.");
    }

    private ModelAndView render(HttpServletRequest request, HttpServletResponse response,
            HttpStatus status, String view, String message) throws IOException {
        if (isRestRequest(request)) {
            writeJson(response, status, message, request.getRequestURI());
            return null;
        }
        ModelAndView mav = new ModelAndView(view);
        mav.setStatus(status);
        return mav;
    }

    /** {@code /api/**}는 다른 API 오류와 같은 {@code Problem} 형식, 그 밖은 기존 형식(뷰 또는 {@link ApiErrorResponse}). */
    private ModelAndView renderMediaTypeError(HttpServletRequest request, HttpServletResponse response,
            HttpStatus status, ApiErrorCode code, String message) throws IOException {
        if (request.getRequestURI().startsWith("/api/")) {
            ApiProblems.write(request, response, objectMapper, status, code, message);
            return null;
        }
        return render(request, response, status, VIEW_500, message);
    }

    /** 로그에 남기는 요청 헤더 값은 길이를 제한한다. */
    private static String truncateHeader(String value) {
        if (value == null || value.length() <= MAX_LOGGED_HEADER_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_LOGGED_HEADER_LENGTH) + "...(truncated)";
    }

    private boolean isRestRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String accept = request.getHeader("Accept");
        return uri.startsWith("/api/")
                || (accept != null && accept.contains("application/json") && !accept.contains("text/html"));
    }

    private void writeJson(HttpServletResponse response, HttpStatus status, String message, String path)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        ApiErrorResponse body = ApiErrorResponse.of(status, message, path);
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}
