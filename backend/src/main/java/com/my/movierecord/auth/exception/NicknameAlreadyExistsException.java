package com.my.movierecord.auth.exception;

/** 다른 사용자가 쓰는 닉네임으로 바꾸려고 할 때. 닉네임 값은 로그에 남지 않게 메시지에 넣지 않는다. */
public class NicknameAlreadyExistsException extends RuntimeException {

    public NicknameAlreadyExistsException() {
        super("Nickname already exists");
    }

    /** 저장 단계의 UNIQUE 제약 위반을 바꿀 때 쓴다. */
    public NicknameAlreadyExistsException(Throwable cause) {
        super("Nickname already exists", cause);
    }
}
