package com.my.movierecord.auth.oauth;

import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.util.Map;

/**
 * OIDC 로그인(Google, scope 에 {@code openid})의 인증 주체. Spring 의 OIDC 경로는 {@link OidcUser}를 요구하므로 ID 토큰을 함께 든다.
 * 속성은 {@link CustomUserPrincipal}과 같이 식별자 하나뿐이다. ID 토큰은 이 요청 안에서만 쓰이고 저장하지 않는다.
 * userinfo 는 부르지 않으므로({@code CustomOidcUserService}) {@link #getUserInfo()}는 null 이다.
 */
public class CustomOidcUserPrincipal extends CustomUserPrincipal implements OidcUser {

    private final OidcIdToken idToken;

    public CustomOidcUserPrincipal(CustomUserPrincipal principal, OidcIdToken idToken) {
        super(principal.getUsername(), principal.getDisplayNickname(), principal.getAuthorities().iterator().next().getAuthority(),
                principal.getAttributes(), principal.nameAttributeKey());
        this.idToken = idToken;
    }

    @Override
    public Map<String, Object> getClaims() {
        return idToken.getClaims();
    }

    @Override
    public OidcUserInfo getUserInfo() {
        return null;
    }

    @Override
    public OidcIdToken getIdToken() {
        return idToken;
    }
}
