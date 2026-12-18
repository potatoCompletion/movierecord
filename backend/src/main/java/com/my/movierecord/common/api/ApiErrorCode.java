package com.my.movierecord.common.api;

/** {@code Problem.code} 값. 스펙({@code api/openapi.yaml})의 응답 설명과 맞춘다. */
public enum ApiErrorCode {
    INVALID_PARAMETER,
    CONTENT_NOT_FOUND,
    /** 감상 기록이 없음. 404. */
    RECORD_NOT_FOUND,
    EXTERNAL_UNAVAILABLE,
    /** 외부 API가 재시도해도 같은 오류(401·403 등 404가 아닌 4xx)를 줌. 502. */
    EXTERNAL_ERROR,
    INTERNAL_ERROR,
    /** 요청 본문 검증 실패. 필드별 오류는 {@code errors}. */
    VALIDATION_FAILED,
    /** 없는 아이디, 틀린 비밀번호, 소셜 로그인 전용 계정(셋을 구분하지 않는다). */
    INVALID_CREDENTIALS,
    /** 비밀번호는 맞지만 관리자 승인 대기 중. */
    ACCOUNT_PENDING,
    /** 비밀번호는 맞지만 관리자가 이용 정지한 계정. */
    ACCOUNT_SUSPENDED,
    USERNAME_TAKEN,
    /** 소셜 첫 가입 쿠키가 없거나 만료되었거나 서명이 틀림. 400. 소셜 로그인부터 다시 한다. */
    SOCIAL_SIGNUP_EXPIRED,
    /** 이미 가입한 소셜 계정으로 다시 가입. 409. */
    SOCIAL_ACCOUNT_EXISTS,
    /** 관리자가 스스로 탈퇴하려 함. 409. */
    CANNOT_WITHDRAW_ADMIN,
    /** 다른 사용자가 쓰는 닉네임으로 변경. 409. */
    NICKNAME_TAKEN,
    /** 리프레시 토큰 없음, 모르는 토큰, 재사용, 사용자 비활성. */
    REFRESH_INVALID,
    REFRESH_EXPIRED,
    /** 로그인이 필요한 API를 인증 없이 호출. */
    UNAUTHENTICATED,
    FORBIDDEN,
    /** 감상 기록의 작성자도 관리자도 아님. 403. */
    RECORD_FORBIDDEN,
    CSRF_INVALID,
    /** 관리자가 처리하려는 회원이 없음. 404. */
    USER_NOT_FOUND,
    /** 회원의 지금 상태에서 할 수 없는 승인·이용 정지·복구. 409. */
    INVALID_STATUS_TRANSITION,
    /** 관리자가 본인 계정을 이용 정지하려 함. 409. */
    CANNOT_SUSPEND_SELF,
    /** 없는 경로(매핑된 핸들러가 없음). 404. 리소스별 404 는 {@code CONTENT_NOT_FOUND} 등 따로 둔 코드를 쓴다. */
    NOT_FOUND,
    /** 경로는 있지만 그 HTTP 메서드는 받지 않음. 405. */
    METHOD_NOT_ALLOWED,
    /** 요청의 {@code Accept}로 줄 수 있는 응답 형식이 없음. 406. */
    NOT_ACCEPTABLE,
    /** 요청 본문의 {@code Content-Type}을 받지 않음. 415. */
    UNSUPPORTED_MEDIA_TYPE,
    /** 레이트리밋 초과. 429. 서버 코드가 아니라 nginx 가 이 코드로 응답한다({@code nginx/default.conf}). */
    RATE_LIMITED
}
