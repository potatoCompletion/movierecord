package com.my.movierecord.common.api;

/**
 * 인증은 통과했지만 API가 사용자를 확정할 수 없을 때(예: 토큰의 사용자가 없거나 비활성). 401 {@code UNAUTHENTICATED}로
 * 응답해, 인증 없이 호출한 경우와 클라이언트가 같게 처리하게 한다.
 */
public class UnauthenticatedException extends RuntimeException {

    public UnauthenticatedException(String message) {
        super(message);
    }
}
