package com.my.movierecord.record.exception;

import jakarta.persistence.EntityNotFoundException;

/**
 * 감상 기록이 없다. {@code @ApiController}는 {@code ApiExceptionHandler}가 404 {@code RECORD_NOT_FOUND} Problem 으로, 화면 컨트롤러는
 * {@code GlobalExceptionHandler}가 {@link EntityNotFoundException}으로 받아 404 화면으로 응답한다.
 */
public class RecordNotFoundException extends EntityNotFoundException {

    public RecordNotFoundException(Long recordId) {
        super("감상 기록을 찾을 수 없습니다. id=" + recordId);
    }
}
