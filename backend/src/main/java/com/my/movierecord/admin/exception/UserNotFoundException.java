package com.my.movierecord.admin.exception;

/** 관리자가 처리하려는 회원이 없을 때. 404 {@code USER_NOT_FOUND}. */
public class UserNotFoundException extends RuntimeException {

    public UserNotFoundException(Long userId) {
        super("user not found: id=" + userId);
    }
}
