package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.SignupForm;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.exception.SocialAccountExistsException;
import com.my.movierecord.auth.exception.UserAlreadyExistsException;
import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class UserService implements UserDetailsService {

    /** {@code V1__init.sql}의 소셜 계정 유니크 제약 이름. */
    static final String PROVIDER_UNIQUE_CONSTRAINT = "uk_user_provider";

    /**
     * 소셜 계정의 비밀번호 칸 값. 어떤 입력과도 맞지 않는다. 소셜 계정의 아이디·비밀번호 로그인은
     * {@link #loadUserByUsername}이 먼저 거절한다.
     */
    private static final String OAUTH_PASSWORD_SENTINEL = "{noop}OAUTH_ACCOUNT_NO_PASSWORD";

    private final UserRepository userRepository;
    private final NewUserSaver newUserSaver;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));
        if (user.getProvider() != null) {
            // OAuth-only accounts must use social login, not form login
            throw new UsernameNotFoundException("Use social login for this account");
        }
        // 계정 상태는 여기서 예외로 던지지 않는다. 비밀번호 검증 전에 상태를 드러내지 않도록
        // 플래그로만 넘기고, FormLoginAuthenticationConfig 의 post-authentication 검사에서 판정한다.
        // PENDING → enabled=false(DisabledException), SUSPENDED → accountNonLocked=false(LockedException)
        return new CustomUserPrincipal(user.getUsername(), user.getPassword(), user.getDisplayNickname(), user.getRole(),
                user.getStatus() != UserStatus.PENDING,
                user.getStatus() != UserStatus.SUSPENDED);
    }

    /**
     * 가입 신청을 PENDING 으로 저장한다({@code POST /api/auth/signup}).
     *
     * <p>아이디 중복은 먼저 조회로 거르고, 동시에 같은 아이디로 가입해 조회를 함께 통과한 경우는 저장 시 유니크 제약
     * ({@code uk_users_username}) 위반을 같은 {@link UserAlreadyExistsException}으로 바꾼다. 그래서 두 경우 모두 409 다.
     *
     * <p>닉네임은 {@link NewUserSaver}가 아이디와 무관한 값으로 정한다. 저장을 시도마다 따로 커밋해야 하므로 이 메서드를 한
     * 트랜잭션으로 묶지 않는다.
     */
    public void signup(SignupForm form) {
        if (userRepository.existsByUsername(form.getUsername())) {
            throw new UserAlreadyExistsException(form.getUsername());
        }
        String encodedPassword = passwordEncoder.encode(form.getPassword());
        try {
            newUserSaver.save(nickname -> User.builder()
                    .username(form.getUsername())
                    .password(encodedPassword)
                    .nickname(nickname)
                    .status(UserStatus.PENDING)
                    .role("ROLE_USER")
                    .build());
        } catch (DataIntegrityViolationException e) {
            // 아이디 유니크 위반은 409 로 이어지는 예외로 바꾸고, 그 밖의 제약 위반은 그대로 둔다(500).
            throw NewUserSaver.violates(e, NewUserSaver.USERNAME_UNIQUE_CONSTRAINT)
                    ? new UserAlreadyExistsException(form.getUsername()) : e;
        }
    }

    /**
     * 만 14세 확인을 받은 소셜 첫 가입을 PENDING 으로 저장한다({@code POST /api/auth/social-signup}). 아이디는 제공자 이름과 식별자로
     * 만들고 닉네임은 자동이다. 이름·이메일은 받지 않는다.
     *
     * <p>{@link #signup}과 같이 트랜잭션으로 묶지 않는다. 같은 확인을 동시에 두 번 보내 조회를 함께 통과하면 저장 시 유니크 제약
     * ({@code uk_user_provider}, {@code uk_users_username}) 위반을 같은 {@link SocialAccountExistsException}으로 바꾼다.
     *
     * @param provider   {@code GOOGLE} 또는 {@code NAVER}(서명 쿠키에서 검증한 값)
     * @param providerId 제공자의 회원 식별자(서명 쿠키에서 검증한 값)
     */
    public void socialSignup(String provider, String providerId) {
        if (userRepository.findByProviderAndProviderId(provider, providerId).isPresent()) {
            throw new SocialAccountExistsException();
        }
        try {
            newUserSaver.save(nickname -> User.builder()
                    .username(provider.toLowerCase(Locale.ROOT) + "_" + providerId)
                    .password(OAUTH_PASSWORD_SENTINEL)
                    .nickname(nickname)
                    .status(UserStatus.PENDING)
                    .role("ROLE_USER")
                    .provider(provider)
                    .providerId(providerId)
                    .build());
        } catch (DataIntegrityViolationException e) {
            if (NewUserSaver.violates(e, PROVIDER_UNIQUE_CONSTRAINT)
                    || NewUserSaver.violates(e, NewUserSaver.USERNAME_UNIQUE_CONSTRAINT)) {
                throw new SocialAccountExistsException(e);
            }
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public boolean isNicknameAvailable(String nickname, Long userId) {
        return !userRepository.existsByNicknameAndIdNot(nickname, userId);
    }

    @Transactional
    public void updateNickname(Long userId, String nickname) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalStateException("사용자를 찾을 수 없습니다. id=" + userId));
        user.updateNickname(nickname);
    }

    @Transactional
    public void recordLogin(String username) {
        userRepository.findByUsername(username).ifPresent(user -> user.recordLogin(LocalDateTime.now(clock)));
    }
}
