package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.SignupForm;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.exception.UserAlreadyExistsException;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.config.JpaAuditingConfig;
import com.my.movierecord.config.PasswordEncoderConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 닉네임 확인과 저장 사이의 경쟁. 다른 요청이 같은 닉네임을 먼저 저장하면 실제 스키마의 {@code uk_users_nickname} 위반이 나는데,
 * 일반·소셜 가입 모두 자동 닉네임을 새로 뽑아 한 번 더 저장해야 한다.
 *
 * <p>재시도는 새 트랜잭션에서 해야 하므로(실패한 트랜잭션은 롤백 전용) 테스트 트랜잭션을 쓰지 않고, 만든 행은 직접 지운다.
 */
@DataJpaTest
@ActiveProfiles("test")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({UserService.class, NewUserSaver.class, PasswordEncoderConfig.class, JpaAuditingConfig.class})
class UserServiceSignupNicknameRaceTest {

    private static final String AUTO_NICKNAME = "관객_\\d{5}";

    /** 제공자에게 사용자 정보를 묻는 부분만 바꾼다. 트랜잭션 경계까지 보려고 실제처럼 빈으로 올린다. */
    @TestConfiguration
    static class SocialUserServiceConfig {
        @Bean
        CustomOAuth2UserService socialUserService(UserRepository userRepository, NewUserSaver newUserSaver) {
            return new CustomOAuth2UserService(userRepository, newUserSaver, request ->
                    new DefaultOAuth2User(Set.of(), Map.of("sub", request.getAdditionalParameters().get("sub")), "sub"));
        }
    }

    @Autowired
    UserService userService;

    @Autowired
    CustomOAuth2UserService socialUserService;

    @MockitoSpyBean
    UserRepository userRepository;

    @AfterEach
    void tearDown() {
        userRepository.findAll().stream()
                .filter(user -> user.getUsername().startsWith("nr_") || "nr-social".equals(user.getProviderId()))
                .forEach(userRepository::delete);
    }

    @Test
    void 자동_닉네임을_다른_가입이_먼저_차지하면_새로_뽑아_한_번_더_저장한다() {
        AtomicReference<String> taken = takeFirstCandidateAfterLookup();

        userService.signup(form("nr_racer"));

        User created = userRepository.findByUsername("nr_racer").orElseThrow();
        assertThat(created.getNickname()).matches(AUTO_NICKNAME).isNotEqualTo(taken.get());
        assertThat(created.getStatus()).isEqualTo(UserStatus.PENDING);
        verify(userRepository, times(2)).saveAndFlush(argThat(user -> "nr_racer".equals(user.getUsername())));
    }

    @Test
    void 소셜_가입도_자동_닉네임을_다른_가입이_먼저_차지하면_새로_뽑아_한_번_더_저장한다() {
        AtomicReference<String> taken = takeFirstCandidateAfterLookup();

        // 저장은 커밋되고, 승인 대기라 로그인은 거절된다.
        assertThatThrownBy(() -> socialUserService.loadUser(googleRequest("nr-social")))
                .isInstanceOf(OAuth2AuthenticationException.class)
                .satisfies(e -> assertThat(((OAuth2AuthenticationException) e).getError().getErrorCode())
                        .isEqualTo("account_pending"));

        User created = userRepository.findByProviderAndProviderId("GOOGLE", "nr-social").orElseThrow();
        assertThat(created.getNickname()).matches(AUTO_NICKNAME).isNotEqualTo(taken.get());
        assertThat(created.getStatus()).isEqualTo(UserStatus.PENDING);
        verify(userRepository, times(2)).saveAndFlush(argThat(user -> "google_nr-social".equals(user.getUsername())));
    }

    @Test
    void 재시도한_닉네임도_차지되면_더_시도하지_않고_실패한다() {
        // 두 번 모두 다른 가입에 진 상황. 저장 단계의 닉네임 위반을 흉내 낸다.
        willThrow(new DataIntegrityViolationException("Duplicate entry for key 'users.uk_users_nickname'"))
                .given(userRepository).saveAndFlush(argThat(user -> "nr_twice".equals(user.getUsername())));

        assertThatThrownBy(() -> userService.signup(form("nr_twice")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .isNotInstanceOf(UserAlreadyExistsException.class);
        verify(userRepository, times(2)).saveAndFlush(any(User.class));
        assertThat(userRepository.findByUsername("nr_twice")).isEmpty();
    }

    /** 첫 닉네임 확인은 "없음"을 봤는데, 저장 직전에 다른 가입이 그 닉네임을 차지한 상황을 만든다. */
    private AtomicReference<String> takeFirstCandidateAfterLookup() {
        AtomicReference<String> taken = new AtomicReference<>();
        willAnswer(invocation -> {
            String candidate = invocation.getArgument(0);
            if (taken.compareAndSet(null, candidate)) {
                saveUser("nr_first", candidate);
                return false;
            }
            return candidate.equals(taken.get());
        }).given(userRepository).existsByNickname(any());
        return taken;
    }

    private void saveUser(String username, String nickname) {
        userRepository.saveAndFlush(User.builder()
                .username(username)
                .password("{noop}x")
                .name("먼저 가입")
                .nickname(nickname)
                .status(UserStatus.PENDING)
                .build());
    }

    private static OAuth2UserRequest googleRequest(String subject) {
        ClientRegistration registration = CommonOAuth2Provider.GOOGLE.getBuilder("google")
                .clientId("test-client")
                .clientSecret("test-secret")
                .build();
        OAuth2AccessToken token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "token",
                Instant.now(), Instant.now().plusSeconds(60));
        return new OAuth2UserRequest(registration, token, Map.of("sub", subject));
    }

    private static SignupForm form(String username) {
        SignupForm form = new SignupForm();
        form.setName("나중 가입");
        form.setUsername(username);
        form.setPassword("pass12345");
        form.setPasswordConfirm("pass12345");
        return form;
    }
}
