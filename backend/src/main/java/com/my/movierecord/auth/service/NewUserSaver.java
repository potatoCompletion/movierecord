package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

/**
 * 새 사용자를 자동 닉네임({@code 관객_48213})으로 저장한다. 일반 가입과 소셜 가입이 함께 쓴다.
 *
 * <p>닉네임은 아이디와 무관한 무작위 값이고, 가입 후 마이페이지에서 바꿀 수 있다. 이미 쓰는 닉네임({@code uk_users_nickname})은
 * 조회로 걸러 다시 뽑는다. 조회와 저장 사이에 다른 가입이 같은 닉네임을 먼저 저장하면 닉네임 유니크 위반이 나는데, 이때는 새로
 * 뽑아 한 번 더 저장한다.
 *
 * <p>트랜잭션 안에서 부르지 않는다. 저장이 제약 위반으로 실패하면 그 트랜잭션은 롤백 전용이 되므로, 다시 저장하려면 새 트랜잭션이어야
 * 한다. 저장({@code saveAndFlush})은 시도마다 리포지토리의 트랜잭션에서 따로 커밋된다.
 */
@Component
@RequiredArgsConstructor
public class NewUserSaver {

    /** {@code V1__init.sql}의 아이디 유니크 제약 이름. */
    static final String USERNAME_UNIQUE_CONSTRAINT = "uk_users_username";
    /** {@code V1__init.sql}의 닉네임 유니크 제약 이름. */
    static final String NICKNAME_UNIQUE_CONSTRAINT = "uk_users_nickname";

    private static final int NICKNAME_ATTEMPTS = 10;
    /** 5자리로 고정한다. 4자리면 아이디가 "관객"인 사용자의 예전 기본 닉네임 형태와 겹친다({@link User#getPublicNickname()}). */
    private static final int NICKNAME_NUMBER_MIN = 10_000;
    private static final int NICKNAME_NUMBER_BOUND = 100_000;

    private final UserRepository userRepository;

    /**
     * @param userWithNickname 닉네임을 받아 저장할 새 사용자를 만든다. 다시 저장할 때는 새 엔티티가 필요해 한 번 더 불린다.
     * @throws DataIntegrityViolationException 닉네임이 아닌 제약을 어겼거나, 두 번째 저장도 실패했을 때
     */
    User save(Function<String, User> userWithNickname) {
        try {
            return userRepository.saveAndFlush(userWithNickname.apply(pickNickname()));
        } catch (DataIntegrityViolationException e) {
            if (!violates(e, NICKNAME_UNIQUE_CONSTRAINT) || violates(e, USERNAME_UNIQUE_CONSTRAINT)) {
                throw e;
            }
            return userRepository.saveAndFlush(userWithNickname.apply(pickNickname()));
        }
    }

    private String pickNickname() {
        for (int attempt = 0; attempt < NICKNAME_ATTEMPTS; attempt++) {
            String candidate = User.DEFAULT_PUBLIC_NAME + "_"
                    + ThreadLocalRandom.current().nextInt(NICKNAME_NUMBER_MIN, NICKNAME_NUMBER_BOUND);
            if (!userRepository.existsByNickname(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("가입 닉네임을 정하지 못했습니다.");
    }

    /** 예외 원인 사슬 어디엔가 제약 이름이 나오는지(대소문자 무시). DB 마다 제약 이름을 싣는 위치가 달라 메시지까지 본다. */
    static boolean violates(Throwable e, String constraintName) {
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
}
