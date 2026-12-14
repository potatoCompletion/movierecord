package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.SignupForm;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.exception.UserAlreadyExistsException;
import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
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
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
public class UserService implements UserDetailsService {

    /** {@code V1__init.sql}의 아이디 유니크 제약 이름. */
    static final String USERNAME_UNIQUE_CONSTRAINT = "uk_users_username";
    /** {@code V1__init.sql}의 닉네임 유니크 제약 이름. */
    static final String NICKNAME_UNIQUE_CONSTRAINT = "uk_users_nickname";
    private static final int NICKNAME_SUFFIX_ATTEMPTS = 10;

    private final UserRepository userRepository;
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
     * <p>기본 닉네임은 아이디와 같다. 다른 사용자가 이미 그 값을 닉네임으로 쓰고 있으면({@code uk_users_nickname})
     * 숫자 접미사를 붙인 닉네임을 쓴다. 닉네임은 가입 후 마이페이지에서 바꿀 수 있으므로, 아이디는 쓸 수 있는데
     * 닉네임 때문에 가입을 막을 이유가 없다. 닉네임 확인과 저장 사이에 다른 요청이 같은 닉네임을 먼저 저장하면 닉네임 유니크
     * 위반이 나는데, 이때는 접미사를 새로 골라 한 번 더 저장한다.
     *
     * <p>메서드 전체를 한 트랜잭션으로 묶지 않는다. 저장이 제약 위반으로 실패하면 그 트랜잭션은 롤백 전용이 되므로, 다시 저장하려면
     * 새 트랜잭션이어야 한다. 저장({@code saveAndFlush})은 시도마다 리포지토리의 트랜잭션에서 따로 커밋된다.
     */
    public void signup(SignupForm form) {
        if (userRepository.existsByUsername(form.getUsername())) {
            throw new UserAlreadyExistsException(form.getUsername());
        }
        String encodedPassword = passwordEncoder.encode(form.getPassword());
        try {
            insertPending(form, encodedPassword, defaultNickname(form.getUsername()));
        } catch (DataIntegrityViolationException e) {
            if (!violates(e, NICKNAME_UNIQUE_CONSTRAINT) || violates(e, USERNAME_UNIQUE_CONSTRAINT)) {
                throw translateSignupConflict(e, form.getUsername());
            }
            try {
                insertPending(form, encodedPassword, suffixedNickname(form.getUsername()));
            } catch (DataIntegrityViolationException retryFailure) {
                throw translateSignupConflict(retryFailure, form.getUsername());
            }
        }
    }

    private void insertPending(SignupForm form, String encodedPassword, String nickname) {
        userRepository.saveAndFlush(User.builder()
                .username(form.getUsername())
                .password(encodedPassword)
                .name(form.getName())
                .nickname(nickname)
                .status(UserStatus.PENDING)
                .role("ROLE_USER")
                .build());
    }

    /** 아이디 유니크 위반은 409 로 이어지는 예외로 바꾸고, 그 밖의 제약 위반은 그대로 둔다(500). */
    private static RuntimeException translateSignupConflict(DataIntegrityViolationException e, String username) {
        return violates(e, USERNAME_UNIQUE_CONSTRAINT) ? new UserAlreadyExistsException(username) : e;
    }

    private String defaultNickname(String username) {
        if (!userRepository.existsByNickname(username)) {
            return username;
        }
        return suffixedNickname(username);
    }

    private String suffixedNickname(String username) {
        for (int attempt = 0; attempt < NICKNAME_SUFFIX_ATTEMPTS; attempt++) {
            String candidate = username + "_" + ThreadLocalRandom.current().nextInt(1000, 10000);
            if (!userRepository.existsByNickname(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("가입 닉네임을 정하지 못했습니다: " + username);
    }

    /** 예외 원인 사슬 어디엔가 제약 이름이 나오는지(대소문자 무시). DB 마다 제약 이름을 싣는 위치가 달라 메시지까지 본다. */
    private static boolean violates(Throwable e, String constraintName) {
        String needle = constraintName.toLowerCase(Locale.ROOT);
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConstraintViolationException cve && cve.getConstraintName() != null
                    && cve.getConstraintName().toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
            if (t.getMessage() != null && t.getMessage().toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        return false;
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
