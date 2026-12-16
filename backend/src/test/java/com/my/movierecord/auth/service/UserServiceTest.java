package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.SignupForm;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.exception.UserAlreadyExistsException;
import com.my.movierecord.auth.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    UserRepository userRepository;

    @Mock
    PasswordEncoder passwordEncoder;

    /** KST 2026-12-11 00:30. UTC 로는 아직 12-10 이다. */
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T15:30:00Z"), ZoneId.of("Asia/Seoul"));

    UserService userService;

    @BeforeEach
    void setUp() {
        userService = new UserService(userRepository, new NewUserSaver(userRepository), passwordEncoder, CLOCK);
    }

    @Test
    void recordLogin_마지막_로그인_시각을_서비스_Clock_기준으로_남긴다() {
        User user = User.builder()
                .username("alice")
                .password("{noop}pw")
                .name("앨리스")
                .status(UserStatus.ACTIVE)
                .role("ROLE_USER")
                .build();
        given(userRepository.findByUsername("alice")).willReturn(Optional.of(user));

        userService.recordLogin("alice");

        assertThat(user.getLastLoginAt()).isEqualTo(LocalDateTime.of(2026, 12, 11, 0, 30));
    }

    @Test
    void signup_새사용자_인코딩된_비밀번호로_저장() {
        SignupForm form = new SignupForm();
        form.setName("홍길동");
        form.setUsername("newuser");
        form.setPassword("pass1234");
        form.setPasswordConfirm("pass1234");
        given(userRepository.existsByUsername("newuser")).willReturn(false);
        given(passwordEncoder.encode("pass1234")).willReturn("encoded");

        userService.signup(form);

        then(userRepository).should().saveAndFlush(any(User.class));
    }

    @Test
    void signup_기본_닉네임은_아이디와_무관한_자동_닉네임() {
        userService.signup(signupForm("newuser"));

        assertThat(savedUser().getNickname()).matches("관객_\\d{5}").doesNotContain("newuser");
    }

    @Test
    void signup_이미_쓰는_자동_닉네임은_다시_뽑는다() {
        given(userRepository.existsByNickname(any())).willReturn(true, true, false);

        userService.signup(signupForm("newuser"));

        then(userRepository).should(times(3)).existsByNickname(any());
        then(userRepository).should().saveAndFlush(any(User.class));
    }

    @Test
    void signup_닉네임을_끝내_정하지_못하면_아이디를_싣지_않은_예외() {
        given(userRepository.existsByNickname(any())).willReturn(true);

        assertThatThrownBy(() -> userService.signup(signupForm("newuser")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("newuser");
        then(userRepository).should(never()).saveAndFlush(any(User.class));
    }

    @Test
    void signup_중복_아이디_예외_발생() {
        SignupForm form = new SignupForm();
        form.setName("홍길동");
        form.setUsername("existing");
        form.setPassword("pass1234");
        form.setPasswordConfirm("pass1234");
        given(userRepository.existsByUsername("existing")).willReturn(true);

        assertThatThrownBy(() -> userService.signup(form))
                .isInstanceOf(UserAlreadyExistsException.class)
                .hasMessageContaining("existing");

        then(userRepository).should(never()).saveAndFlush(any());
    }

    @Test
    void loadUserByUsername_존재하는_사용자_반환() {
        User user = User.builder()
                .username("testuser")
                .password("encoded_pw")
                .name("테스터")
                .status(UserStatus.ACTIVE)
                .role("ROLE_USER")
                .build();
        given(userRepository.findByUsername("testuser")).willReturn(Optional.of(user));

        UserDetails result = userService.loadUserByUsername("testuser");

        assertThat(result.getUsername()).isEqualTo("testuser");
        assertThat(result.getPassword()).isEqualTo("encoded_pw");
        assertThat(result.isEnabled()).isTrue();
    }

    @Test
    void loadUserByUsername_PENDING_사용자는_예외없이_비활성으로_반환() {
        given(userRepository.findByUsername("pending")).willReturn(Optional.of(formUser("pending", UserStatus.PENDING)));

        UserDetails result = userService.loadUserByUsername("pending");

        // 상태 검사는 비밀번호 검증 이후(post-authentication) 단계에서 한다.
        assertThat(result.isEnabled()).isFalse();
        assertThat(result.isAccountNonLocked()).isTrue();
    }

    @Test
    void loadUserByUsername_WITHDRAWN_사용자는_예외없이_잠금으로_반환() {
        given(userRepository.findByUsername("withdrawn")).willReturn(Optional.of(formUser("withdrawn", UserStatus.WITHDRAWN)));

        UserDetails result = userService.loadUserByUsername("withdrawn");

        assertThat(result.isAccountNonLocked()).isFalse();
        assertThat(result.isEnabled()).isTrue();
    }

    @Test
    void loadUserByUsername_ACTIVE_사용자는_활성_잠금해제로_반환() {
        given(userRepository.findByUsername("active")).willReturn(Optional.of(formUser("active", UserStatus.ACTIVE)));

        UserDetails result = userService.loadUserByUsername("active");

        assertThat(result.isEnabled()).isTrue();
        assertThat(result.isAccountNonLocked()).isTrue();
    }

    private User formUser(String username, UserStatus status) {
        return User.builder()
                .username(username)
                .password("encoded_pw")
                .name("테스터")
                .status(status)
                .role("ROLE_USER")
                .build();
    }

    @Test
    void loadUserByUsername_없는_사용자_예외() {
        given(userRepository.findByUsername("unknown")).willReturn(Optional.empty());

        assertThatThrownBy(() -> userService.loadUserByUsername("unknown"))
                .isInstanceOf(UsernameNotFoundException.class)
                .hasMessageContaining("unknown");
    }

    @Test
    void loadUserByUsername_OAuth계정_폼로그인_거부() {
        User oauthUser = User.builder()
                .username("google_g001")
                .password("{noop}OAUTH_ACCOUNT_NO_PASSWORD")
                .name("소셜사용자")
                .status(UserStatus.ACTIVE)
                .role("ROLE_USER")
                .provider("GOOGLE")
                .providerId("g001")
                .build();
        given(userRepository.findByUsername("google_g001")).willReturn(Optional.of(oauthUser));

        assertThatThrownBy(() -> userService.loadUserByUsername("google_g001"))
                .isInstanceOf(UsernameNotFoundException.class);
    }

    private static SignupForm signupForm(String username) {
        SignupForm form = new SignupForm();
        form.setName("홍길동");
        form.setUsername(username);
        form.setPassword("pass1234");
        form.setPasswordConfirm("pass1234");
        return form;
    }

    private User savedUser() {
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        then(userRepository).should().saveAndFlush(captor.capture());
        return captor.getValue();
    }
}
