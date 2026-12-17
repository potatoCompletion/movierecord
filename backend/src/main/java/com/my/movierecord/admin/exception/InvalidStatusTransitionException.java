package com.my.movierecord.admin.exception;

import com.my.movierecord.auth.enums.UserStatus;

/** 회원의 지금 상태에서 할 수 없는 처리일 때. 409 {@code INVALID_STATUS_TRANSITION}. */
public class InvalidStatusTransitionException extends RuntimeException {

    public InvalidStatusTransitionException(Long userId, UserStatus target) {
        super("status transition not allowed: id=" + userId + ", target=" + target);
    }
}
