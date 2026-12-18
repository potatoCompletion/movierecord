package com.my.movierecord.auth.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;

/**
 * OAuth2(비 OIDC) 소셜 로그인. 지금은 Naver 가 이 경로다(프로필 API {@code /v1/nid/me}의 {@code response.id}만 읽는다).
 * scope 에 {@code openid}가 있는 등록(Google)은 Spring 이 {@link CustomOidcUserService}로 보낸다.
 */
@Service
public class CustomOAuth2UserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

    private final SocialLoginResolver resolver;
    private final OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate;

    @Autowired
    public CustomOAuth2UserService(SocialLoginResolver resolver) {
        this(resolver, new DefaultOAuth2UserService());
    }

    CustomOAuth2UserService(SocialLoginResolver resolver, OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate) {
        this.resolver = resolver;
        this.delegate = delegate;
    }

    /** 판정은 {@link SocialLoginResolver#resolve}. 처음 로그인한 사용자의 계정은 만들지 않는다. */
    @Override
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        OAuth2User oAuth2User = delegate.loadUser(userRequest);
        return resolver.resolve(userRequest.getClientRegistration().getRegistrationId(),
                userRequest.getClientRegistration().getProviderDetails().getUserInfoEndpoint().getUserNameAttributeName(),
                oAuth2User.getAttributes());
    }
}
