package com.my.movierecord.common.api;

/** {@code Problem.code} 값. 스펙({@code api/openapi.yaml})의 응답 설명과 맞춘다. */
public enum ApiErrorCode {
    INVALID_PARAMETER,
    CONTENT_NOT_FOUND,
    EXTERNAL_UNAVAILABLE,
    INTERNAL_ERROR
}
