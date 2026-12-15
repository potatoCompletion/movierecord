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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class TokenServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private JwtProvider jwtProvider;

    /** KST 2026-12-11 00:30. UTC 로는 아직 12-10 15:30 이라, 시각이 JVM 시간대가 아니라 Clock(Asia/Seoul)을 따르는지 드러난다. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T15:30:00Z"), ZoneId.of("Asia/Seoul"));
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 11, 0, 30);

    private TokenService tokenService;

    @BeforeEach
    void setUp() {
        tokenService = new TokenService(userRepository, refreshTokenRepository, jwtProvider, 1209600, CLOCK);
    }

    @Test
    @DisplayName("발급 시각·만료 시각은 서비스 Clock(Asia/Seoul) 기준 로컬 시각이다(만료 = 발급 + 14일)")
    void issue_usesServiceClock() {
        given(jwtProvider.createAccessToken(anyString(), any(), anyString(), any(), any())).willReturn("access-jwt");

        tokenService.issueTokenPair(activeUser(1L, "alice"));

        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(saved.capture());
        assertThat(saved.getValue().getIssuedAt()).isEqualTo(NOW);
        assertThat(saved.getValue().getExpiresAt()).isEqualTo(NOW.plusDays(14));
    }

    @Test
    @DisplayName("refresh: 만료 판정과 폐기 시각은 서비스 Clock 기준이다(만료 1초 전은 재발급, 1초 지나면 만료)")
    void refresh_expiryBoundary_usesServiceClock() {
        RefreshToken almost = token(1L, "fam-a", NOW.plusSeconds(1));
        given(refreshTokenRepository.findByTokenHash(anyString())).willReturn(Optional.of(almost));
        given(refreshTokenRepository.revokeIfActive(anyString(), any())).willReturn(1);
        given(userRepository.findById(1L)).willReturn(Optional.of(activeUser(1L, "alice")));
        given(jwtProvider.createAccessToken(anyString(), any(), anyString(), any(), any())).willReturn("new-access");

        tokenService.refresh("raw-a");
        verify(refreshTokenRepository).revokeIfActive(anyString(), eq(NOW));

        RefreshToken expired = token(1L, "fam-b", NOW.minusSeconds(1));
        given(refreshTokenRepository.findByTokenHash(anyString())).willReturn(Optional.of(expired));

        assertThatThrownBy(() -> tokenService.refresh("raw-b")).isInstanceOf(ExpiredRefreshTokenException.class);
        assertThat(expired.getRevokedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("issueTokenPair: 액세스 토큰 발급 + 리프레시 해시 DB 저장")
    void issueTokenPair_persists() {
        User user = activeUser(1L, "alice");
        given(jwtProvider.createAccessToken(anyString(), any(), anyString(), any(), any())).willReturn("access-jwt");

        TokenPair pair = tokenService.issueTokenPair(user);

        assertThat(pair.accessToken()).isEqualTo("access-jwt");
        assertThat(pair.refreshToken()).isNotBlank();
        verify(refreshTokenRepository).save(any(RefreshToken.class));
    }

    @Test
    @DisplayName("refresh: 유효 토큰이면 이전 토큰 폐기 후 같은 family 로 재발급")
    void refresh_rotatesWithinSameFamily() {
        User user = activeUser(1L, "alice");
        RefreshToken current = validToken(1L, "fam-1");
        given(refreshTokenRepository.findByTokenHash(anyString())).willReturn(Optional.of(current));
        given(refreshTokenRepository.revokeIfActive(anyString(), any())).willReturn(1);
        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        given(jwtProvider.createAccessToken(anyString(), any(), anyString(), any(), any())).willReturn("new-access");

        TokenPair pair = tokenService.refresh("raw-refresh");

        assertThat(pair.accessToken()).isEqualTo("new-access");
        verify(refreshTokenRepository).revokeIfActive(anyString(), any());

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(captor.capture());
        assertThat(captor.getValue().getFamilyId()).isEqualTo("fam-1");
    }

    @Test
    @DisplayName("refresh: 동시 재발급 레이스에서 CAS 패배(0행) 시 재사용으로 간주해 family 폐기 후 401")
    void refresh_lostRotationRace_reuseDetected() {
        RefreshToken current = validToken(1L, "fam-1");
        given(refreshTokenRepository.findByTokenHash(anyString())).willReturn(Optional.of(current));
        // 스냅샷은 미폐기지만, 조건부 UPDATE 가 0행 → 다른 동시 요청이 먼저 토큰을 소비해 재발급함.
        given(refreshTokenRepository.revokeIfActive(anyString(), any())).willReturn(0);

        assertThatThrownBy(() -> tokenService.refresh("raw-refresh"))
                .isInstanceOf(InvalidRefreshTokenException.class);

        verify(refreshTokenRepository).revokeFamilyIfActive(eq("fam-1"), any());
        verify(refreshTokenRepository, never()).save(any());
        verify(userRepository, never()).findById(any());
    }

    @Test
    @DisplayName("refresh: 이미 폐기된 토큰 재사용 시 family 전체 폐기 후 401")
    void refresh_reuseDetected_revokesFamily() {
        RefreshToken revoked = validToken(1L, "fam-1");
        revoked.revoke(NOW.minusMinutes(1));
        given(refreshTokenRepository.findByTokenHash(anyString())).willReturn(Optional.of(revoked));

        assertThatThrownBy(() -> tokenService.refresh("raw-refresh"))
                .isInstanceOf(InvalidRefreshTokenException.class);

        verify(refreshTokenRepository).revokeFamilyIfActive(eq("fam-1"), any());
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    @DisplayName("refresh: 만료된 토큰이면 폐기 후 ExpiredRefreshTokenException")
    void refresh_expiredToken_throws() {
        RefreshToken expired = RefreshToken.builder()
                .userId(1L).tokenHash("h").familyId("fam-1")
                .issuedAt(NOW.minusDays(20))
                .expiresAt(NOW.minusDays(1))
                .build();
        given(refreshTokenRepository.findByTokenHash(anyString())).willReturn(Optional.of(expired));

        assertThatThrownBy(() -> tokenService.refresh("raw-refresh"))
                .isInstanceOf(ExpiredRefreshTokenException.class);

        assertThat(expired.isRevoked()).isTrue();
    }

    @Test
    @DisplayName("refresh: WITHDRAWN 사용자면 family 폐기 후 401 (재발급할 때마다 상태 재확인)")
    void refresh_withdrawnUser_rejected() {
        User withdrawn = user(1L, "alice", UserStatus.WITHDRAWN);
        RefreshToken current = validToken(1L, "fam-1");
        given(refreshTokenRepository.findByTokenHash(anyString())).willReturn(Optional.of(current));
        given(refreshTokenRepository.revokeIfActive(anyString(), any())).willReturn(1);
        given(userRepository.findById(1L)).willReturn(Optional.of(withdrawn));

        assertThatThrownBy(() -> tokenService.refresh("raw-refresh"))
                .isInstanceOf(InvalidRefreshTokenException.class);

        verify(refreshTokenRepository).revokeFamilyIfActive(eq("fam-1"), any());
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    @DisplayName("refresh: 알 수 없는 토큰이면 401")
    void refresh_unknownToken_throws() {
        given(refreshTokenRepository.findByTokenHash(anyString())).willReturn(Optional.empty());

        assertThatThrownBy(() -> tokenService.refresh("raw-refresh"))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    @DisplayName("revoke: 로그아웃 시 그 family 를 조건부 UPDATE 로 폐기")
    void revoke_revokesFamily() {
        RefreshToken current = validToken(1L, "fam-1");
        given(refreshTokenRepository.findByTokenHash(anyString())).willReturn(Optional.of(current));

        tokenService.revoke("raw-refresh");

        verify(refreshTokenRepository).revokeFamilyIfActive(eq("fam-1"), any());
    }

    @Test
    @DisplayName("revokeSession: 로그인 id(family)와 사용자 id 로 조건부 UPDATE (다른 사용자 토큰은 조건에서 빠진다)")
    void revokeSession_revokesFamilyOfUser() {
        tokenService.revokeSession("fam-9", 1L);

        verify(refreshTokenRepository).revokeFamilyOfUserIfActive(eq("fam-9"), eq(1L), eq(NOW));
    }

    @Test
    @DisplayName("revokeSession: 빈 값이면 아무것도 하지 않는다")
    void revokeSession_blank_noop() {
        tokenService.revokeSession(" ", 1L);

        verify(refreshTokenRepository, never()).revokeFamilyOfUserIfActive(anyString(), any(), any());
    }

    @Test
    @DisplayName("revokeAllForUser: 사용자 단위 조건부 UPDATE")
    void revokeAllForUser_conditionalUpdate() {
        tokenService.revokeAllForUser(7L);

        verify(refreshTokenRepository).revokeAllOfUserIfActive(eq(7L), eq(NOW));
    }

    @Test
    @DisplayName("발급하는 액세스 토큰에 그 로그인의 id(family)를 넣는다")
    void issue_putsFamilyIdIntoAccessToken() {
        User user = activeUser(1L, "alice");
        given(jwtProvider.createAccessToken(anyString(), any(), anyString(), any(), any())).willReturn("access-jwt");

        tokenService.issueTokenPair(user);

        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(saved.capture());
        verify(jwtProvider).createAccessToken("alice", 1L, "ROLE_USER", "alice", saved.getValue().getFamilyId());
    }

    // ─── helpers ─────────────────────────────────────────────────────────────

    private User activeUser(Long id, String username) {
        return user(id, username, UserStatus.ACTIVE);
    }

    private User user(Long id, String username, UserStatus status) {
        User user = User.builder()
                .username(username)
                .password("{noop}pw")
                .name("이름")
                .nickname(username)
                .status(status)
                .role("ROLE_USER")
                .build();
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    private RefreshToken validToken(Long userId, String familyId) {
        return token(userId, familyId, NOW.plusDays(14));
    }

    private RefreshToken token(Long userId, String familyId, LocalDateTime expiresAt) {
        return RefreshToken.builder()
                .userId(userId)
                .tokenHash("hash-" + familyId)
                .familyId(familyId)
                .issuedAt(expiresAt.minusDays(14))
                .expiresAt(expiresAt)
                .build();
    }
}
