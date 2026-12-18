package com.my.movierecord.auth.enums;

/**
 * 회원 상태. {@code SUSPENDED}는 관리자의 이용 정지로, 데이터를 지우지 않고 관리자가 복구할 수 있다. 회원이 스스로 탈퇴하면 상태를
 * 바꾸지 않고 계정과 기록을 지운다({@code AccountWithdrawalService}).
 */
public enum UserStatus {
    PENDING, ACTIVE, SUSPENDED
}
