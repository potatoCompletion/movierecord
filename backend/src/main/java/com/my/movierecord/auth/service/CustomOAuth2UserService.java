package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.oauth.OAuthAttributes;
import com.my.movierecord.auth.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;

@Service
public class CustomOAuth2UserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

    private final UserRepository userRepository;
    private final NewUserSaver newUserSaver;
    private final OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate;

    @Autowired
    public CustomOAuth2UserService(UserRepository userRepository, NewUserSaver newUserSaver) {
        this(userRepository, newUserSaver, new DefaultOAuth2UserService());
    }

    CustomOAuth2UserService(UserRepository userRepository, NewUserSaver newUserSaver,
                            OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate) {
        this.userRepository = userRepository;
        this.newUserSaver = newUserSaver;
        this.delegate = delegate;
    }

    /**
     * 처음 로그인한 소셜 사용자는 PENDING 으로 저장하고, 승인 대기·탈퇴 상태면 예외로 로그인을 거절한다.
     *
     * <p>트랜잭션으로 묶지 않는다. 저장은 {@link NewUserSaver}가 시도마다 따로 커밋하므로 뒤이은 거절 예외로 되돌려지지 않고,
     * 제공자에게 사용자 정보를 묻는 동안 DB 연결을 잡지도 않는다.
     */
    @Override
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        OAuth2User oAuth2User = delegate.loadUser(userRequest);

        String registrationId = userRequest.getClientRegistration().getRegistrationId();
        String userNameAttributeName = userRequest.getClientRegistration()
                .getProviderDetails().getUserInfoEndpoint().getUserNameAttributeName();

        OAuthAttributes attrs = OAuthAttributes.of(registrationId, userNameAttributeName, oAuth2User.getAttributes());

        User user = saveOrUpdate(attrs);

        if (user.getStatus() == UserStatus.PENDING) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("account_pending", "Account is awaiting admin approval", null));
        }
        if (user.getStatus() == UserStatus.WITHDRAWN) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("account_withdrawn", "Account has been withdrawn", null));
        }

        return new CustomUserPrincipal(
                user.getUsername(),
                user.getDisplayNickname(),
                user.getRole(),
                attrs.attributes(),
                attrs.nameAttributeKey()
        );
    }

    private User saveOrUpdate(OAuthAttributes attrs) {
        return userRepository
                .findByProviderAndProviderId(attrs.provider(), attrs.providerId())
                .orElseGet(() -> newUserSaver.save(nickname -> createUser(attrs, nickname)));
    }

    private User createUser(OAuthAttributes attrs, String nickname) {
        String username = attrs.provider().toLowerCase() + "_" + attrs.providerId();
        return User.builder()
                .username(username)
                // sentinel value — never matches any real password input;
                // form-login for OAuth accounts is rejected in UserService.loadUserByUsername
                .password("{noop}OAUTH_ACCOUNT_NO_PASSWORD")
                .name(attrs.name() != null ? attrs.name() : "소셜 사용자")
                .nickname(nickname)
                .status(UserStatus.PENDING)
                .role("ROLE_USER")
                .provider(attrs.provider())
                .providerId(attrs.providerId())
                .build();
    }
}
