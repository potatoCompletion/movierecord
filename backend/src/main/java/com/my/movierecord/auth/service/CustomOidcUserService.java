package com.my.movierecord.auth.service;

import com.my.movierecord.auth.oauth.CustomOidcUserPrincipal;
import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

/**
 * OIDC 소셜 로그인(scope 에 {@code openid}가 있는 등록, 지금은 Google). ID 토큰의 {@code sub}만 회원 식별자로 읽는다.
 *
 * <p>scope 는 설정({@code GOOGLE_OAUTH_SCOPE}, 기본 {@code openid})이다. {@code openid email}처럼 다른 값을 더해도 userinfo 엔드포인트를
 * 부르지 않고 ID 토큰의 클레임 중 {@code sub} 말고는 읽거나 저장하지 않는다. Google 공식 문서는 {@code sub}를 사용자 식별자로 쓰라고 하며,
 * 예전 userinfo 경로가 저장한 {@code provider_id}도 같은 {@code sub} 값이다.
 */
@Service
public class CustomOidcUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {

    private final SocialLoginResolver resolver;
    private final OAuth2UserService<OidcUserRequest, OidcUser> delegate;

    @Autowired
    public CustomOidcUserService(SocialLoginResolver resolver) {
        this(resolver, idTokenOnly());
    }

    CustomOidcUserService(SocialLoginResolver resolver, OAuth2UserService<OidcUserRequest, OidcUser> delegate) {
        this.resolver = resolver;
        this.delegate = delegate;
    }

    /** ID 토큰 검증은 Spring 이 하고, userinfo 는 scope 와 관계없이 부르지 않는다. */
    static OidcUserService idTokenOnly() {
        OidcUserService service = new OidcUserService();
        service.setRetrieveUserInfo(request -> false);
        return service;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest userRequest) throws OAuth2AuthenticationException {
        OidcUser oidcUser = delegate.loadUser(userRequest);
        CustomUserPrincipal principal = resolver.resolve(userRequest.getClientRegistration().getRegistrationId(),
                IdTokenClaimNames.SUB, oidcUser.getIdToken().getClaims());
        return new CustomOidcUserPrincipal(principal, oidcUser.getIdToken());
    }
}
