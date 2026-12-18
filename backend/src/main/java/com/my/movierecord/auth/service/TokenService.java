package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.RefreshToken;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.TokenPair;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.exception.ExpiredRefreshTokenException;
import com.my.movierecord.auth.exception.InvalidRefreshTokenException;
import com.my.movierecord.auth.repository.RefreshTokenRepository;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.security.JwtProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.UUID;

/**
 * 액세스/리프레시 토큰 발급·재발급·폐기.
 *
 * <p>리프레시 토큰은 원문이 아니라 SHA-256 해시로 DB에 저장하고 DB 만으로 판정한다. 재발급할 때 이전 토큰을 폐기(rotation)하고, 이미 폐기된 토큰이
 * 다시 제출되면 같은 family 전체를 폐기한다(재사용 탐지). 재발급할 때마다 사용자 상태를 DB에서 재확인한다.
 *
 * <p>발급·만료·폐기 시각({@code issued_at}·{@code expires_at}·{@code revoked_at})은 서비스 {@link Clock}(Asia/Seoul) 기준
 * 로컬 시각이다. 만료 판정과 정리 작업({@code RefreshTokenCleanupScheduler})도 같은 Clock 을 쓴다.
 */
@Service
@Slf4j
public class TokenService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int REFRESH_TOKEN_BYTES = 32;

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtProvider jwtProvider;
    private final Duration refreshTtl;
    private final Clock clock;

    public TokenService(UserRepository userRepository,
                        RefreshTokenRepository refreshTokenRepository,
                        JwtProvider jwtProvider,
                        @Value("${app.jwt.refresh-token-ttl-seconds:1209600}") long refreshTtlSeconds,
                        Clock clock) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.jwtProvider = jwtProvider;
        this.refreshTtl = Duration.ofSeconds(refreshTtlSeconds);
        this.clock = clock;
    }

    @Transactional
    public TokenPair issueTokenPair(User user) {
        return issue(user, UUID.randomUUID().toString());
    }

    /**
     * 재발급. 실패 경로(재사용·동시 재발급 패배·비활성 사용자 → family 폐기, 만료 → 그 토큰 폐기)는 폐기한 뒤 예외를 던진다. 이 폐기는
     * 오류 응답과 함께 확정돼야 하므로 두 예외로는 롤백하지 않는다({@code noRollbackFor}). 새 토큰 발급은 예외를 던지지 않는 성공
     * 경로에서만 하므로, 예외 경로에서 커밋되는 변경은 폐기뿐이다. 그 밖의 예외(DB 오류 등)는 그대로 롤백한다.
     */
    @Transactional(noRollbackFor = {InvalidRefreshTokenException.class, ExpiredRefreshTokenException.class})
    public TokenPair refresh(String rawRefreshToken) {
        String hash = sha256(rawRefreshToken);

        RefreshToken token = refreshTokenRepository.findByTokenHash(hash)
                .orElseThrow(() -> new InvalidRefreshTokenException("Unknown refresh token"));

        LocalDateTime now = LocalDateTime.now(clock);

        if (token.isRevoked()) {
            // 이미 폐기된 토큰의 재제출 → 재사용 탐지: family 전체 폐기.
            revokeFamily(token.getFamilyId(), now);
            throw new InvalidRefreshTokenException("Refresh token reuse detected");
        }
        if (token.isExpired(now)) {
            token.revoke(now);
            throw new ExpiredRefreshTokenException("Refresh token expired");
        }

        // 원자적 one-time-use 소비(CAS): WHERE revoked_at IS NULL 조건부 UPDATE 로 동시 재발급을 직렬화한다.
        // 동일 토큰으로 두 요청이 동시에 들어와도 DB 행 잠금으로 정확히 하나만 1행을 갱신(승자)하고,
        // 나머지는 0행 → 이미 재발급에 쓰였거나 폐기된 것으로 간주해 재사용 탐지(family 전체 폐기)를 트리거한다.
        // (findByTokenHash 스냅샷만으로는 TOCTOU 레이스를 막을 수 없어 이 원자적 갱신이 유일한 게이트다.)
        int claimed = refreshTokenRepository.revokeIfActive(hash, now);
        if (claimed == 0) {
            revokeFamily(token.getFamilyId(), now);
            throw new InvalidRefreshTokenException("Refresh token reuse detected");
        }
        User user = userRepository.findById(token.getUserId())
                .orElseThrow(() -> new InvalidRefreshTokenException("User not found for refresh token"));
        if (user.getStatus() != UserStatus.ACTIVE) {
            revokeFamily(token.getFamilyId(), now);
            throw new InvalidRefreshTokenException("User is not active: " + user.getStatus());
        }

        // 재발급: 같은 family 로 새 쌍 발급(현재 토큰은 위 CAS 로 이미 폐기됨).
        return issue(user, token.getFamilyId());
    }

    /** 이용 정지·회원 탈퇴·강제 로그아웃 시 해당 사용자의 모든 리프레시 토큰을 폐기한다(재갱신 차단). 조건부 UPDATE 한 번이다. */
    @Transactional
    public void revokeAllForUser(Long userId) {
        refreshTokenRepository.revokeAllOfUserIfActive(userId, LocalDateTime.now(clock));
    }

    /**
     * 로그아웃: 이 리프레시 토큰이 속한 로그인(family)을 끝낸다. 토큰 자체와 같은 family 의 남은 토큰을 모두 폐기한다.
     */
    @Transactional
    public void revoke(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        String hash = sha256(rawRefreshToken);
        refreshTokenRepository.findByTokenHash(hash).ifPresent(token -> {
            // family id 는 바뀌지 않으므로 이 조회로 충분하다. 폐기는 조건부 UPDATE(토큰 자체 포함)로 한다.
            revokeFamily(token.getFamilyId(), LocalDateTime.now(clock));
        });
    }

    /**
     * 로그아웃: 로그인 id(액세스 토큰의 {@code sid} = family id)로 그 로그인의 리프레시 토큰을 모두 폐기한다. 리프레시 쿠키가
     * 실리지 않는 경로({@code POST /auth/logout})에서 쓴다. 토큰의 사용자({@code userId})와 같은 사용자의 토큰만 폐기한다.
     */
    @Transactional
    public void revokeSession(String familyId, Long userId) {
        if (familyId == null || familyId.isBlank() || userId == null) {
            return;
        }
        int revoked = refreshTokenRepository.revokeFamilyOfUserIfActive(familyId, userId, LocalDateTime.now(clock));
        log.debug("로그아웃: 로그인 id 로 리프레시 토큰 {}개 폐기", revoked);
    }

    private TokenPair issue(User user, String familyId) {
        String accessToken = jwtProvider.createAccessToken(
                user.getUsername(), user.getId(), user.getRole(), user.getDisplayNickname(), familyId);

        String rawRefreshToken = generateRawRefreshToken();
        String hash = sha256(rawRefreshToken);
        LocalDateTime now = LocalDateTime.now(clock);

        RefreshToken entity = RefreshToken.builder()
                .userId(user.getId())
                .tokenHash(hash)
                .familyId(familyId)
                .issuedAt(now)
                .expiresAt(now.plus(refreshTtl))
                .build();
        refreshTokenRepository.save(entity);

        return new TokenPair(accessToken, rawRefreshToken);
    }

    /**
     * family 의 아직 폐기되지 않은 토큰을 조건부 UPDATE 한 번으로 폐기한다. 조회 후 엔티티별로 폐기하면 트랜잭션의 읽기 스냅샷에 없는
     * 토큰(다른 트랜잭션이 그 뒤에 커밋한 토큰)을 놓칠 수 있어서다. UPDATE 뒤 영속성 컨텍스트가 비워지므로, 부른 뒤에는 이 트랜잭션에서
     * 엔티티를 쓰지 않는다(지금 호출부는 모두 바로 예외를 던지거나 끝난다).
     */
    private void revokeFamily(String familyId, LocalDateTime now) {
        int revoked = refreshTokenRepository.revokeFamilyIfActive(familyId, now);
        log.debug("family 폐기: {}개", revoked);
    }

    private static String generateRawRefreshToken() {
        byte[] bytes = new byte[REFRESH_TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
