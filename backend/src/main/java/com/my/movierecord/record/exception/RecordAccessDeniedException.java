package com.my.movierecord.record.exception;

import org.springframework.security.access.AccessDeniedException;

/**
 * 감상 기록을 수정·삭제할 권한이 없다(작성자도 관리자도 아님).
 *
 * <p>{@link AccessDeniedException} 을 상속한다. {@code @ApiController} 에서는 {@code ApiExceptionHandler} 가
 * 403 {@code RECORD_FORBIDDEN} Problem 으로 응답한다.
 */
public class RecordAccessDeniedException extends AccessDeniedException {

    public RecordAccessDeniedException(Long recordId) {
        super("감상 기록을 수정·삭제할 권한이 없습니다. id=" + recordId);
    }
}
