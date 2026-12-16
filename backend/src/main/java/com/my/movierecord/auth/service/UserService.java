package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.SignupForm;
import com.my.movierecord.auth.enums.UserStatus;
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
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class UserService implements UserDetailsService {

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
        // PENDING → enabled=false(DisabledException), WITHDRAWN → accountNonLocked=false(LockedException)
        return new CustomUserPrincipal(user.getUsername(), user.getPassword(), user.getDisplayNickname(), user.getRole(),
                user.getStatus() != UserStatus.PENDING,
                user.getStatus() != UserStatus.WITHDRAWN);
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
                    .name(form.getName())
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

    @Transactional(readOnly = true)
    public List<User> findAllUsers() {
        return userRepository.findAllForAdmin(UserStatus.WITHDRAWN);
    }

    /** 관리자 화면처럼 요청 경로의 id 로 찾는 곳에서 쓴다. 없는 id 는 사용자 입력이므로 예외 대신 빈 값으로 돌려준다. */
    @Transactional(readOnly = true)
    public Optional<User> findById(Long id) {
        return userRepository.findById(id);
    }

    @Transactional
    public void withdrawUser(Long id) {
        userRepository.findById(id).ifPresent(User::withdraw);
    }

    @Transactional(readOnly = true)
    public List<User> findPendingUsers() {
        return userRepository.findAllByStatus(UserStatus.PENDING);
    }

    @Transactional(readOnly = true)
    public List<User> findWithdrawnUsers() {
        return userRepository.findAllByStatus(UserStatus.WITHDRAWN);
    }

    @Transactional
    public void approveUser(Long id) {
        userRepository.findById(id).ifPresent(User::approve);
    }

    @Transactional
    public void restoreUser(Long id) {
        userRepository.findById(id).ifPresent(User::approve);
    }

    @Transactional
    public void recordLogin(String username) {
        userRepository.findByUsername(username).ifPresent(user -> user.recordLogin(LocalDateTime.now(clock)));
    }
}
