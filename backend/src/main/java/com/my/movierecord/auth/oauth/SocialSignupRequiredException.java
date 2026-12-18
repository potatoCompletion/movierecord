package com.my.movierecord.auth.oauth;

import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;

/**
 * 처음 로그인한 소셜 사용자. 계정은 아직 만들지 않았다. 실패 핸들러({@code OAuth2LoginFailureHandler})가 식별자를 서명 쿠키
 * ({@code SocialSignupCookie})에 담고 만 14세 확인 화면으로 보낸다. 계정은 확인을 받은 뒤 {@code POST /api/auth/social-signup}이 만든다.
 *
 * <p>식별자는 서버 안에서만 쓰고 메시지에 넣지 않는다.
 */
public class SocialSignupRequiredException extends OAuth2AuthenticationException {

    public static final String ERROR_CODE = "signup_required";

    private final String provider;
    private final String providerId;

    public SocialSignupRequiredException(String provider, String providerId) {
        super(new OAuth2Error(ERROR_CODE, "Age confirmation is required before creating the account", null));
        this.provider = provider;
        this.providerId = providerId;
    }

    public String getProvider() {
        return provider;
    }

    public String getProviderId() {
        return providerId;
    }
}
