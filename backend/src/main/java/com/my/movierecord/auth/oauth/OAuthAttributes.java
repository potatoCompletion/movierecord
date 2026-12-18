package com.my.movierecord.auth.oauth;

import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;

import java.util.Map;

/**
 * 소셜 로그인 제공자가 준 사용자 정보에서 회원 식별자만 꺼낸 값.
 *
 * <p>이름·이메일 등 다른 항목은 읽지 않는다. 제공자 설정이나 scope 에 따라 응답에 들어 있더라도 여기서 버린다. 인증 주체에 남기는
 * 속성({@link #attributes()})도 식별자 하나뿐이다.
 *
 * @param providerId       제공자의 회원 식별자(Google 은 {@code sub}, Naver 는 프로필 응답의 {@code response.id})
 * @param provider         {@code GOOGLE} 또는 {@code NAVER}
 * @param attributes       인증 주체의 속성. {@code nameAttributeKey → providerId} 하나만 담는다
 * @param nameAttributeKey 속성에서 식별자를 가리키는 키
 */
public record OAuthAttributes(
        String providerId,
        String provider,
        Map<String, Object> attributes,
        String nameAttributeKey
) {

    /** {@code users.provider_id} 길이. 이보다 긴 식별자는 정상 응답이 아니다. */
    private static final int MAX_PROVIDER_ID_LENGTH = 255;

    public static OAuthAttributes of(String registrationId, String userNameAttributeName, Map<String, Object> attributes) {
        return switch (registrationId) {
            case "google" -> ofGoogle(userNameAttributeName, attributes);
            case "naver"  -> ofNaver(attributes);
            default -> throw new OAuth2AuthenticationException(
                    new OAuth2Error("unsupported_provider", "Unknown provider: " + registrationId, null));
        };
    }

    private static OAuthAttributes ofNaver(Map<String, Object> attributes) {
        if (!(attributes.get("response") instanceof Map<?, ?> response)) {
            throw new OAuth2AuthenticationException(new OAuth2Error("invalid_user_info_response"));
        }
        return identified("NAVER", "id", response.get("id"));
    }

    private static OAuthAttributes ofGoogle(String userNameAttributeName, Map<String, Object> attributes) {
        return identified("GOOGLE", userNameAttributeName, attributes.get(userNameAttributeName));
    }

    private static OAuthAttributes identified(String provider, String key, Object rawId) {
        if (!(rawId instanceof String providerId) || providerId.isBlank()
                || providerId.length() > MAX_PROVIDER_ID_LENGTH || providerId.chars().anyMatch(Character::isISOControl)) {
            throw new OAuth2AuthenticationException(new OAuth2Error("missing_provider_id"));
        }
        return new OAuthAttributes(providerId, provider, Map.of(key, providerId), key);
    }
}
