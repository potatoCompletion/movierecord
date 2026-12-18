package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.oauth.CustomOidcUserPrincipal;
import com.my.movierecord.auth.oauth.SocialSignupRequiredException;
import com.my.movierecord.auth.repository.UserRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * OIDC 경로(Google). 실제 {@code OidcUserService}({@link CustomOidcUserService#idTokenOnly()})를 쓴다. userinfo 주소는 닿을 수 없는
 * 값이라, scope 에 {@code email}이 있어도 userinfo 를 부르면 테스트가 실패한다. ID 토큰에 이름·이메일 클레임이 있어도 {@code sub}만 읽는다.
 */
class CustomOidcUserServiceTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final CustomOidcUserService service = new CustomOidcUserService(new SocialLoginResolver(userRepository));

    @ParameterizedTest(name = "scope={0}")
    @ValueSource(strings = {"openid", "openid,email", "openid,profile,email"})
    @DisplayName("scope 와 관계없이 userinfo 를 부르지 않고 sub 로 기존 회원을 찾는다. 주체 속성은 sub 하나다")
    void activeUser_usesSubOnly(String scope) {
        given(userRepository.findByProviderAndProviderId("GOOGLE", "g-sub-1")).willReturn(Optional.of(user(UserStatus.ACTIVE)));

        OidcUser result = service.loadUser(request(scope.split(",")));

        assertThat(result).isInstanceOf(CustomOidcUserPrincipal.class);
        assertThat(result.getName()).isEqualTo("g-sub-1");
        assertThat(result.getAttributes()).containsExactly(Map.entry("sub", "g-sub-1"));
        assertThat(result.getUserInfo()).isNull();
        verify(userRepository, never()).saveAndFlush(any());
    }

    @ParameterizedTest(name = "scope={0}")
    @ValueSource(strings = {"openid", "openid,email"})
    @DisplayName("처음 로그인한 사용자는 계정을 만들지 않고 signup_required")
    void newUser_requiresSignup(String scope) {
        given(userRepository.findByProviderAndProviderId("GOOGLE", "g-sub-1")).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.loadUser(request(scope.split(","))))
                .isInstanceOfSatisfying(SocialSignupRequiredException.class, ex -> {
                    assertThat(ex.getProvider()).isEqualTo("GOOGLE");
                    assertThat(ex.getProviderId()).isEqualTo("g-sub-1");
                });
        verify(userRepository, never()).saveAndFlush(any());
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("이용 정지 회원은 account_suspended")
    void suspendedUser_rejected() {
        given(userRepository.findByProviderAndProviderId("GOOGLE", "g-sub-1")).willReturn(Optional.of(user(UserStatus.SUSPENDED)));

        assertThatThrownBy(() -> service.loadUser(request("openid")))
                .satisfies(ex -> assertThat(((org.springframework.security.oauth2.core.OAuth2AuthenticationException) ex)
                        .getError().getErrorCode()).isEqualTo("account_suspended"));
    }

    private static OidcUserRequest request(String... scopes) {
        ClientRegistration registration = ClientRegistration.withRegistrationId("google")
                .clientId("test-client")
                .clientSecret("test-secret")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope(scopes)
                .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .tokenUri("https://oauth2.googleapis.com/token")
                .jwkSetUri("https://www.googleapis.com/oauth2/v3/certs")
                // 닿을 수 없는 주소. 부르면 예외로 테스트가 실패한다.
                .userInfoUri("http://127.0.0.1:9/userinfo-must-not-be-called")
                .userNameAttributeName("sub")
                .clientName("Google")
                .build();
        Instant now = Instant.now();
        OAuth2AccessToken accessToken = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "token",
                now, now.plusSeconds(3600), Set.of(scopes));
        OidcIdToken idToken = OidcIdToken.withTokenValue("id-token")
                .issuer("https://accounts.google.com")
                .subject("g-sub-1")
                .audience(Set.of("test-client"))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(3600))
                .claim("name", "홍길동")
                .claim("email", "hong@gmail.com")
                .build();
        return new OidcUserRequest(registration, accessToken, idToken);
    }

    private static User user(UserStatus status) {
        return User.builder()
                .username("google_g-sub-1")
                .password("{noop}OAUTH_ACCOUNT_NO_PASSWORD")
                .status(status)
                .role("ROLE_USER")
                .provider("GOOGLE")
                .providerId("g-sub-1")
                .build();
    }
}
