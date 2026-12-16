package com.my.movierecord.record.exception;

import org.springframework.security.access.AccessDeniedException;

/**
 * 감상 기록을 수정·삭제할 권한이 없다(작성자도 관리자도 아님).
 *
 * <p>{@link AccessDeniedException} 을 상속하므로 호출한 곳에서 따로 처리하지 않으면 403 이 된다: {@code @ApiController} 는
 * {@code ApiExceptionHandler} 가 403 {@code RECORD_FORBIDDEN} Problem 으로, 그 밖의 화면 컨트롤러는 {@code GlobalExceptionHandler} 가
 * 403 오류 화면으로 응답한다. 서버 렌더링 기록 화면({@code RecordController})은 이 예외를 직접 잡아 안내 메시지와 함께
 * 목록으로 돌려보낸다.
 */
public class RecordAccessDeniedException extends AccessDeniedException {

    public RecordAccessDeniedException(Long recordId) {
        super("감상 기록을 수정·삭제할 권한이 없습니다. id=" + recordId);
    }
}
