package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.oauth.OAuthAttributes;
import com.my.movierecord.auth.oauth.SocialSignupRequiredException;
import com.my.movierecord.auth.repository.UserRepository;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.stereotype.Component;

/**
 * 소셜 로그인 공통 판정. OAuth2 경로({@link CustomOAuth2UserService}, Naver)와 OIDC 경로({@link CustomOidcUserService}, Google)가
 * 함께 쓴다.
 *
 * <p>여기서는 계정을 만들지 않는다. 처음 로그인한 사용자는 {@link SocialSignupRequiredException}으로 돌려보내고, 만 14세 확인을 받은 뒤
 * {@code POST /api/auth/social-signup}이 만든다. 승인 대기·이용 정지 계정은 예외로 로그인을 거절한다.
 *
 * <p>트랜잭션으로 묶지 않는다(조회 한 번). 제공자에게 사용자 정보를 묻는 동안 DB 연결을 잡지 않는다.
 */
@Component
@RequiredArgsConstructor
public class SocialLoginResolver {

    private final UserRepository userRepository;

    /**
     * @param registrationId        {@code google} 또는 {@code naver}
     * @param userNameAttributeName 제공자 설정의 식별자 속성 이름
     * @param attributes            제공자가 준 속성(OIDC 는 ID 토큰 클레임). 식별자 말고는 읽지 않는다
     * @throws SocialSignupRequiredException 아직 가입하지 않은 소셜 계정
     * @throws OAuth2AuthenticationException 승인 대기({@code account_pending})·이용 정지({@code account_suspended})
     */
    public CustomUserPrincipal resolve(String registrationId, String userNameAttributeName, Map<String, Object> attributes) {
        OAuthAttributes attrs = OAuthAttributes.of(registrationId, userNameAttributeName, attributes);
        User user = userRepository.findByProviderAndProviderId(attrs.provider(), attrs.providerId())
                .orElseThrow(() -> new SocialSignupRequiredException(attrs.provider(), attrs.providerId()));

        if (user.getStatus() == UserStatus.PENDING) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("account_pending", "Account is awaiting admin approval", null));
        }
        if (user.getStatus() == UserStatus.SUSPENDED) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("account_suspended", "Account has been suspended", null));
        }
        return new CustomUserPrincipal(user.getUsername(), user.getDisplayNickname(), user.getRole(),
                attrs.attributes(), attrs.nameAttributeKey());
    }
}
