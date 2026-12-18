package com.my.movierecord.auth.exception;

/** 관리자가 스스로 탈퇴하려 함. 관리자가 사라지지 않게 막는다. 409 {@code CANNOT_WITHDRAW_ADMIN}. */
public class AdminWithdrawalException extends RuntimeException {

    public AdminWithdrawalException() {
        super("admin account cannot withdraw itself");
    }
}
