package com.my.movierecord.common.client;

/** 설정 객체의 {@code toString()} 등에서 키·토큰 값을 드러내지 않기 위한 마스킹. */
public final class SecretMask {

    static final String MASK = "****";

    private SecretMask() {
    }

    /** 값이 있으면 {@value #MASK}, 없으면 그 상태(null/empty)만 돌려준다. */
    public static String mask(String value) {
        if (value == null) {
            return "null";
        }
        return value.isEmpty() ? "(empty)" : MASK;
    }
}
