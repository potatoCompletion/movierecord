package com.my.movierecord.admin.exception;

/** 관리자가 본인 계정을 이용 정지하려 할 때. 409 {@code CANNOT_SUSPEND_SELF}. */
public class SelfSuspensionException extends RuntimeException {

    public SelfSuspensionException() {
        super("admin tried to suspend own account");
    }
}
