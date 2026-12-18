package com.my.movierecord.common.exception;

import com.my.movierecord.common.api.ApiExceptionHandler;
import com.my.movierecord.common.api.ApiProblems;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * {@link ApiExceptionHandler}가 받지 않는 오류: 핸들러를 고르기 전에 나는 오류(없는 경로 404, 405, 406, 415 등)와
 * {@code @ApiController}가 아닌 핸들러(로그아웃 대체 경로)의 예외.
 *
 * <p>화면은 모두 SPA 라 경로와 관계없이 {@code Problem} JSON 이다. 본문은 상태별 고정 문구이고 예외 메시지·스택은 싣지 않는다
 * ({@link ApiProblems#writeForStatus}). {@code /api} 밖의 404 는 nginx 가 SPA 404 화면으로 바꾼다.
 *
 * <p>응답은 메시지 컨버터를 거치지 않고 직접 쓴다. 406 처럼 요청의 {@code Accept}로 고를 형식이 없을 때도 본문을 쓸 수 있다.
 */
@Slf4j
@ControllerAdvice
public class GlobalExceptionHandler {

    private static final int MAX_LOGGED_HEADER_LENGTH = 200;

    private final ObjectMapper objectMapper;

    public GlobalExceptionHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 요청의 {@code Accept}로 줄 수 있는 형식이 없음 → 406. 핸들러를 고르기 전에 나므로 {@code ApiExceptionHandler} 범위 밖이다.
     * (예: 본문 없는 {@code /api/auth/*} 응답에 {@code Accept: application/json}만 보낸 경우.)
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public void handle406(HttpMediaTypeNotAcceptableException ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        log.warn("406 Not Acceptable: {} {} (Accept={})", request.getMethod(), request.getRequestURI(),
                truncateHeader(request.getHeader("Accept")));
        ApiProblems.writeForStatus(response, objectMapper, ex.getStatusCode().value(), request.getRequestURI());
    }

    /** 요청 본문의 {@code Content-Type}을 받지 않음 → 415. 406 과 같이 핸들러를 고르기 전에 난다. */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public void handle415(HttpMediaTypeNotSupportedException ex, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        log.warn("415 Unsupported Media Type: {} {} (Content-Type={})", request.getMethod(), request.getRequestURI(),
                truncateHeader(request.getContentType()));
        ApiProblems.writeForStatus(response, objectMapper, ex.getStatusCode().value(), request.getRequestURI());
    }

    /**
     * 그 밖의 예외. Spring MVC 가 상태를 정해 둔 예외({@link ErrorResponse}: 없는 경로 404, 405, 필수 파라미터 누락 400 등)는 그
     * 상태와 헤더({@code Allow} 등)를 그대로 쓰고 WARN, 나머지는 500 이고 ERROR(스택은 로그에만)다.
     */
    @ExceptionHandler(Exception.class)
    public void handleOther(Exception ex, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        if (ex instanceof ErrorResponse errorResponse) {
            int status = errorResponse.getStatusCode().value();
            log.warn("{} at {} {}: {}", status, request.getMethod(), request.getRequestURI(),
                    ex.getClass().getSimpleName());
            errorResponse.getHeaders().forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
            ApiProblems.writeForStatus(response, objectMapper, status, request.getRequestURI());
            return;
        }
        log.error("500 Internal Server Error at {} {}", request.getMethod(), request.getRequestURI(), ex);
        ApiProblems.writeForStatus(response, objectMapper, 500, request.getRequestURI());
    }

    /** 로그에 남기는 요청 헤더 값은 길이를 제한한다. */
    private static String truncateHeader(String value) {
        if (value == null || value.length() <= MAX_LOGGED_HEADER_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_LOGGED_HEADER_LENGTH) + "...(truncated)";
    }
}
