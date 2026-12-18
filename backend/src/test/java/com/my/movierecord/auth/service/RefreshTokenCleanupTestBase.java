package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.RefreshToken;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.TokenPair;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.exception.InvalidRefreshTokenException;
import com.my.movierecord.auth.repository.RefreshTokenRepository;
import com.my.movierecord.auth.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 만료된 리프레시 토큰 행 정리({@link RefreshTokenCleanupService})를 실제 DB 로 본다. H2(MODE=MySQL)와 MySQL(Testcontainers)
 * 하위 클래스가 같은 검사를 돌린다.
 *
 * <p>같은 컨텍스트를 쓰는 다른 테스트 클래스가 남긴 행이 있을 수 있으므로, 지운 행 수는 실행 직전 대상 행 수와 비교한다.
 */
abstract class RefreshTokenCleanupTestBase {

    private static final Duration RETENTION = Duration.ofDays(7);
    private static final Long TOKEN_ONLY_USER_ID = 876_543L;

    @Autowired
    RefreshTokenCleanupService cleanupService;
    @Autowired
    RefreshTokenRepository repository;
    @Autowired
    UserRepository userRepository;
    @Autowired
    TokenService tokenService;
    /** 서비스 Clock(Asia/Seoul). TokenService 가 만료 판정에 쓰는 것과 같은 기준으로 테스트 행의 시각을 만든다. */
    @Autowired
    Clock clock;

    private final List<Long> userIds = new ArrayList<>(List.of(TOKEN_ONLY_USER_ID));

    @AfterEach
    void tearDown() {
        repository.deleteAll(repository.findAll().stream().filter(t -> userIds.contains(t.getUserId())).toList());
        userRepository.deleteAllById(userIds.stream().filter(id -> !id.equals(TOKEN_ONLY_USER_ID)).toList());
        userIds.retainAll(List.of(TOKEN_ONLY_USER_ID));
    }

    @Test
    @DisplayName("만료 뒤 보관 기간이 넘은 행만 지우고, 경계 시각에 만료된 행과 보관 중인 행·미만료 행은 남긴다")
    void purgeExpired_deletesOnlyRowsPastRetention() {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime cutoff = now.minus(RETENTION);

        Long pastRetention = save(cutoff.minusSeconds(1), null);
        Long revokedPastRetention = save(now.minusDays(30), now.minusDays(40));
        Long atCutoff = save(cutoff, null);
        Long withinRetention = save(cutoff.plusSeconds(1), now.minusDays(1));
        Long revokedNotExpired = save(now.plusDays(13), now.minusDays(1));
        Long active = save(now.plusDays(14), null);
        long expected = countExpiredBefore(cutoff);

        int deleted = cleanupService.purgeExpired(now);

        assertThat(deleted).isEqualTo(expected).isGreaterThanOrEqualTo(2);
        assertThat(repository.findAllById(List.of(pastRetention, revokedPastRetention))).isEmpty();
        assertThat(repository.findAllById(List.of(atCutoff, withinRetention, revokedNotExpired, active)))
                .extracting(RefreshToken::getId)
                .containsExactlyInAnyOrder(atCutoff, withinRetention, revokedNotExpired, active);
        assertThat(countExpiredBefore(cutoff)).isZero();
    }

    @Test
    @DisplayName("묶음 크기보다 대상이 많으면 여러 번 나눠 모두 지운다")
    void purgeExpired_deletesInBatches() {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime cutoff = now.minus(RETENTION);
        List<Long> targets = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            targets.add(save(cutoff.minusDays(i + 1), null));
        }
        Long kept = save(cutoff.plusHours(1), null);
        long expected = countExpiredBefore(cutoff);
        RefreshTokenCleanupService smallBatches =
                new RefreshTokenCleanupService(repository, new RefreshTokenCleanupProperties(RETENTION, 2));

        int deleted = smallBatches.purgeExpired(now);

        assertThat(deleted).isEqualTo(expected).isGreaterThanOrEqualTo(5);
        assertThat(repository.findAllById(targets)).isEmpty();
        assertThat(repository.findById(kept)).isPresent();
    }

    @Test
    @DisplayName("재사용 탐지 회귀: 정리 뒤에도 재발급으로 폐기된(미만료) 토큰이 남아, 다시 오면 family 전체가 폐기된다")
    void purgeExpired_keepsRevokedUnexpiredRows_soReuseDetectionStillWorks() {
        User user = createUser();
        TokenPair initial = tokenService.issueTokenPair(user);
        TokenPair rotated = tokenService.refresh(initial.refreshToken());

        cleanupService.purgeExpired(LocalDateTime.now(clock));

        assertThat(repository.findByTokenHash(sha256(initial.refreshToken())))
                .hasValueSatisfying(t -> assertThat(t.isRevoked()).isTrue());
        assertThatThrownBy(() -> tokenService.refresh(initial.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .hasMessageContaining("reuse");
        // 재사용 탐지가 family 를 폐기했으므로 재발급으로 받은 토큰도 더는 쓸 수 없다.
        assertThat(repository.findByTokenHash(sha256(rotated.refreshToken())))
                .hasValueSatisfying(t -> assertThat(t.isRevoked()).isTrue());
        assertThatThrownBy(() -> tokenService.refresh(rotated.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    @DisplayName("지워진 토큰이 다시 오면 모르는 토큰으로 거부된다(401 REFRESH_INVALID 와 같은 예외)")
    void deletedToken_isRejectedAsUnknown() {
        String raw = "cleanup-" + UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(clock);
        save(sha256(raw), now.minus(RETENTION).minusDays(1), null);

        cleanupService.purgeExpired(now);

        assertThat(repository.findByTokenHash(sha256(raw))).isEmpty();
        assertThatThrownBy(() -> tokenService.refresh(raw))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .hasMessageContaining("Unknown");
    }

    @Test
    @DisplayName("사용자 행이 없는 토큰(탈퇴와 동시에 진행된 재발급이 남긴 것)은 만료 여부와 관계없이 지우고, 있는 사용자의 토큰은 남긴다")
    void purgeOrphaned_deletesOnlyTokensWithoutUser() {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        Long orphanActive = save(now.plusDays(14), null);
        Long orphanRevoked = save(now.plusDays(13), now.minusDays(1));
        User user = createUser();
        Long owned = save(user.getId(), sha256(UUID.randomUUID().toString()), now.plusDays(14), null);

        int deleted = cleanupService.purgeOrphaned();

        assertThat(deleted).isGreaterThanOrEqualTo(2);
        assertThat(repository.findAllById(List.of(orphanActive, orphanRevoked))).isEmpty();
        assertThat(repository.findById(owned)).isPresent();
        assertThat(cleanupService.purgeOrphaned()).isZero();
    }

    private long countExpiredBefore(LocalDateTime cutoff) {
        return repository.findAll().stream().filter(t -> t.getExpiresAt().isBefore(cutoff)).count();
    }

    private Long save(LocalDateTime expiresAt, LocalDateTime revokedAt) {
        return save(UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", ""),
                expiresAt, revokedAt);
    }

    private Long save(String hash, LocalDateTime expiresAt, LocalDateTime revokedAt) {
        return save(TOKEN_ONLY_USER_ID, hash, expiresAt, revokedAt);
    }

    private Long save(Long userId, String hash, LocalDateTime expiresAt, LocalDateTime revokedAt) {
        RefreshToken token = RefreshToken.builder()
                .userId(userId)
                .tokenHash(hash)
                .familyId(UUID.randomUUID().toString())
                .issuedAt(expiresAt.minusDays(14))
                .expiresAt(expiresAt)
                .build();
        if (revokedAt != null) {
            token.revoke(revokedAt);
        }
        return repository.save(token).getId();
    }

    private User createUser() {
        String username = "cleanup-" + UUID.randomUUID().toString().substring(0, 8);
        User user = userRepository.save(User.builder()
                .username(username)
                .password("{noop}pw")
                .nickname(username)
                .status(UserStatus.ACTIVE)
                .role("ROLE_USER")
                .build());
        userIds.add(user.getId());
        return user;
    }

    private static String sha256(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
