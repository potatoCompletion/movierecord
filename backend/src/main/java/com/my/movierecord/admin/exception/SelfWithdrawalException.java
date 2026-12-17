package com.my.movierecord.admin.exception;

/** 관리자가 본인 계정을 탈퇴시키려 할 때. 409 {@code CANNOT_WITHDRAW_SELF}. */
public class SelfWithdrawalException extends RuntimeException {

    public SelfWithdrawalException() {
        super("admin tried to withdraw own account");
    }
}
