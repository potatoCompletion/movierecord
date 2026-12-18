package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.oauth.SocialSignupRequiredException;
import com.my.movierecord.auth.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** OAuth2(비 OIDC) 경로, 지금은 Naver. 판정은 {@link SocialLoginResolver}가 한다. */
@ExtendWith(MockitoExtension.class)
class CustomOAuth2UserServiceTest {

    /** 제공 정보 설정이 남아 이름·이메일까지 온 Naver 프로필 응답. */
    private static final Map<String, Object> NAVER_PROFILE = Map.of("resultcode", "00", "message", "success",
            "response", Map.of("id", "n001", "name", "김철수", "email", "kim@naver.com"));

    @Mock
    private UserRepository userRepository;

    @Mock
    private OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate;

    private CustomOAuth2UserService service;

    @BeforeEach
    void setUp() {
        service = new CustomOAuth2UserService(new SocialLoginResolver(userRepository), delegate);
    }

    @Test
    @DisplayName("처음 로그인한 사용자 — 계정을 만들지 않고 signup_required(식별자만 실음)")
    void newUser_isNotSavedAndRequiresSignup() {
        OAuth2UserRequest request = naverRequest();
        when(delegate.loadUser(request)).thenReturn(naverUser(NAVER_PROFILE));
        when(userRepository.findByProviderAndProviderId("NAVER", "n001")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.loadUser(request))
                .isInstanceOfSatisfying(SocialSignupRequiredException.class, ex -> {
                    assertThat(ex.getError().getErrorCode()).isEqualTo("signup_required");
                    assertThat(ex.getProvider()).isEqualTo("NAVER");
                    assertThat(ex.getProviderId()).isEqualTo("n001");
                    assertThat(ex.getMessage()).doesNotContain("n001", "김철수", "kim@naver.com");
                });
        verify(userRepository, never()).save(any());
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("기존 활성 사용자 — 저장 없이 주체를 돌려주고 속성은 식별자 하나뿐이다")
    void activeUser_returnsPrincipalWithIdOnly() {
        OAuth2UserRequest request = naverRequest();
        when(delegate.loadUser(request)).thenReturn(naverUser(NAVER_PROFILE));
        when(userRepository.findByProviderAndProviderId("NAVER", "n001")).thenReturn(Optional.of(user(UserStatus.ACTIVE)));

        OAuth2User result = service.loadUser(request);

        assertThat(result.getName()).isEqualTo("n001");
        assertThat(result.getAuthorities()).anyMatch(a -> "ROLE_USER".equals(a.getAuthority()));
        assertThat(result.getAttributes()).containsExactly(Map.entry("id", "n001"));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("승인 대기 — account_pending")
    void pendingUser_throwsAccountPending() {
        assertRejected(UserStatus.PENDING, "account_pending");
    }

    @Test
    @DisplayName("이용 정지 — account_suspended")
    void suspendedUser_throwsAccountSuspended() {
        assertRejected(UserStatus.SUSPENDED, "account_suspended");
    }

    private void assertRejected(UserStatus status, String code) {
        OAuth2UserRequest request = naverRequest();
        when(delegate.loadUser(request)).thenReturn(naverUser(NAVER_PROFILE));
        when(userRepository.findByProviderAndProviderId("NAVER", "n001")).thenReturn(Optional.of(user(status)));

        assertThatThrownBy(() -> service.loadUser(request))
                .isInstanceOf(OAuth2AuthenticationException.class)
                .isNotInstanceOf(SocialSignupRequiredException.class)
                .satisfies(ex -> assertThat(((OAuth2AuthenticationException) ex).getError().getErrorCode()).isEqualTo(code));
        verify(userRepository, never()).saveAndFlush(any());
    }

    // ─── helpers ───────────────────────────────────────────────────────────────

    private static OAuth2UserRequest naverRequest() {
        ClientRegistration registration = ClientRegistration
                .withRegistrationId("naver")
                .clientId("test-client")
                .clientSecret("test-secret")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri("https://nid.naver.com/oauth2.0/authorize")
                .tokenUri("https://nid.naver.com/oauth2.0/token")
                .userInfoUri("https://openapi.naver.com/v1/nid/me")
                .userNameAttributeName("response")
                .clientName("Naver")
                .build();
        OAuth2AccessToken token = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER, "token", Instant.now(), Instant.now().plusSeconds(3600));
        return new OAuth2UserRequest(registration, token);
    }

    private static OAuth2User naverUser(Map<String, Object> attributes) {
        return new DefaultOAuth2User(Set.of(), attributes, "response");
    }

    private static User user(UserStatus status) {
        return User.builder()
                .username("naver_n001")
                .password("{noop}OAUTH_ACCOUNT_NO_PASSWORD")
                .status(status)
                .role("ROLE_USER")
                .provider("NAVER")
                .providerId("n001")
                .build();
    }
}
