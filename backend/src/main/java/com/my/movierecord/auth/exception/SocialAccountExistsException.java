package com.my.movierecord.auth.exception;

/** 이미 가입한 소셜 계정으로 다시 가입하려 함(같은 확인을 두 번 보냄 등). 409 {@code SOCIAL_ACCOUNT_EXISTS}. */
public class SocialAccountExistsException extends RuntimeException {

    public SocialAccountExistsException() {
        super("social account already exists");
    }

    public SocialAccountExistsException(Throwable cause) {
        super("social account already exists", cause);
    }
}
