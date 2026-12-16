package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.SignupForm;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.exception.UserAlreadyExistsException;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.config.JpaAuditingConfig;
import com.my.movierecord.config.PasswordEncoderConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.willReturn;

/**
 * 실제 스키마(Flyway V1)의 유니크 제약으로 회원가입 충돌을 검증한다. 같은 아이디로 동시에 가입하면 둘 다 중복 조회를 통과할
 * 수 있는데, 그때 저장 단계의 제약 위반도 409 로 이어지는 {@link UserAlreadyExistsException}이어야 한다(500 아님).
 */
@DataJpaTest
@ActiveProfiles("test")
@Import({UserService.class, NewUserSaver.class, PasswordEncoderConfig.class, JpaAuditingConfig.class})
class UserServiceSignupConflictTest {

    @Autowired
    UserService userService;

    @MockitoSpyBean
    UserRepository userRepository;

    @Test
    void 중복_조회를_통과한_동시_가입도_아이디_중복으로_바꾼다() {
        userRepository.saveAndFlush(User.builder()
                .username("race_user")
                .password("{noop}x")
                .name("먼저 가입")
                .nickname("race_first")
                .status(UserStatus.PENDING)
                .build());
        // 다른 요청이 조회 직후 같은 아이디를 저장한 상황: 조회는 "없음"을 본다.
        willReturn(false).given(userRepository).existsByUsername("race_user");

        assertThatThrownBy(() -> userService.signup(form("race_user")))
                .isInstanceOf(UserAlreadyExistsException.class);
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
