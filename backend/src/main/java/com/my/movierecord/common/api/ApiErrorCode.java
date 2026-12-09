package com.my.movierecord.common.api;

/** {@code Problem.code} 값. 스펙({@code api/openapi.yaml})의 응답 설명과 맞춘다. */
public enum ApiErrorCode {
    INVALID_PARAMETER,
    CONTENT_NOT_FOUND,
    EXTERNAL_UNAVAILABLE,
    /** 외부 API가 재시도해도 같은 오류(401·403 등 404가 아닌 4xx)를 줌. 502. */
    EXTERNAL_ERROR,
    INTERNAL_ERROR
}
