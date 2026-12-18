package com.my.movierecord.auth.service;

import com.my.movierecord.auth.api.ActiveUsers;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.exception.AdminWithdrawalException;
import com.my.movierecord.auth.repository.RefreshTokenRepository;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.common.api.ApiProblems.FieldViolation;
import com.my.movierecord.common.api.FieldValidationException;
import com.my.movierecord.common.api.UnauthenticatedException;
import com.my.movierecord.record.repository.WatchRecordRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원 탈퇴({@code POST /api/me/withdrawal}). 본인 계정과 그 회원의 데이터를 즉시 지운다. 되돌릴 수 없다.
 *
 * <p>한 트랜잭션이다. 계정 행을 쓰기 잠금으로 읽고, 본인 확인을 거친 뒤 감정 태그 → 감상 기록 → 리프레시 토큰 → 계정 순으로 지운다.
 * 본인 확인이 실패하면 아무것도 지우기 전에 끝나고, 지우는 도중 실패하면 트랜잭션이 모두 되돌린다. 감상 기록은 익명으로 남기지 않는다.
 *
 * <p>집계: 무라벨 평점({@code ContentDetailApiService})과 TOP 평점({@code HomeApiService} → {@code WatchRecordRepository.findTopRated})은
 * 캐시 없이 요청마다 기록에서 계산하므로, 기록을 지우면 바로 빠진다. 서버 캐시({@code CacheConfig})에는 기록에서 만든 값이 없어 비울 것이 없다.
 *
 * <p>작품({@code content})은 개인정보가 아니고 다른 회원의 기록과 함께 쓰므로 남긴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountWithdrawalService {

    /** 소셜 회원(비밀번호 없음)의 본인 확인 문구. 화면이 같은 문구를 보여 주고 그대로 입력받는다. */
    public static final String SOCIAL_CONFIRMATION_PHRASE = "회원 탈퇴";

    private static final String ROLE_ADMIN = "ROLE_ADMIN";

    private final UserRepository userRepository;
    private final WatchRecordRepository watchRecordRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;

    /**
     * @param username     액세스 토큰의 아이디(본인). 다른 회원은 지정할 수 없다
     * @param password     아이디·비밀번호 회원의 지금 비밀번호
     * @param confirmation 소셜 회원의 확인 문구({@link #SOCIAL_CONFIRMATION_PHRASE})
     * @throws UnauthenticatedException 로그인하지 않았거나, 계정이 없거나 활성 상태가 아닐 때(401)
     * @throws AdminWithdrawalException 관리자 계정(409)
     * @throws FieldValidationException 본인 확인 실패(400). 아무것도 지우지 않는다
     */
    @Transactional
    public void withdraw(@Nullable String username, @Nullable String password, @Nullable String confirmation) {
        User user = (username == null ? null : userRepository.findByUsernameForUpdate(username).orElse(null));
        // ActiveUsers 와 같은 기준이다(활성 상태, 토큰의 회원 id 일치). 잠근 행으로 다시 판단한다.
        if (user == null || user.getStatus() != UserStatus.ACTIVE || !ActiveUsers.matchesTokenUserId(user)) {
            throw new UnauthenticatedException("no active user for this request");
        }
        if (ROLE_ADMIN.equals(user.getRole())) {
            throw new AdminWithdrawalException();
        }
        verifyIdentity(user, password, confirmation);

        Long userId = user.getId();
        int emotions = watchRecordRepository.deleteEmotionsOfUser(userId);
        int records = watchRecordRepository.deleteAllOfUser(userId);
        int tokens = refreshTokenRepository.deleteAllOfUser(userId);
        if (userRepository.deleteUserById(userId) != 1) {
            // 잠근 행이라 일어나지 않는다. 일어나면 롤백해 일부만 지워진 상태를 남기지 않는다.
            throw new IllegalStateException("user row was not deleted: id=" + userId);
        }
        // 아이디·닉네임은 개인정보라 남기지 않는다. 내부 id 와 건수만 남긴다.
        log.info("Account withdrawn: userId={}, records={}, emotions={}, refreshTokens={}", userId, records, emotions, tokens);
    }

    private void verifyIdentity(User user, @Nullable String password, @Nullable String confirmation) {
        if (user.getProvider() != null) {
            if (!SOCIAL_CONFIRMATION_PHRASE.equals(confirmation)) {
                throw new FieldValidationException(List.of(new FieldViolation("confirmation", "mismatch",
                        "확인 문구를 정확히 입력해주세요: " + SOCIAL_CONFIRMATION_PHRASE)));
            }
            return;
        }
        if (password == null || password.isEmpty()) {
            throw new FieldValidationException(List.of(new FieldViolation("password", "NotBlank", "비밀번호를 입력해주세요.")));
        }
        if (!passwordEncoder.matches(password, user.getPassword())) {
            throw new FieldValidationException(List.of(new FieldViolation("password", "mismatch", "비밀번호가 맞지 않습니다.")));
        }
    }
}
