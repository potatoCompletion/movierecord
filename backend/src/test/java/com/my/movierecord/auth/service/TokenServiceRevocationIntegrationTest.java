package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.RefreshToken;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.TokenPair;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.exception.ExpiredRefreshTokenException;
import com.my.movierecord.auth.exception.InvalidRefreshTokenException;
import com.my.movierecord.auth.repository.RefreshTokenRepository;
import com.my.movierecord.auth.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 토큰 재발급이 실패로 끝나는 경로에서 한 폐기가 실제 트랜잭션에서 확정되는지 본다. 단위 테스트(Mockito)로는 트랜잭션 경계가 보이지
 * 않으므로 실제 컨텍스트(H2, MODE=MySQL)와 실제 {@link TokenService} 프록시로 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
class TokenServiceRevocationIntegrationTest {

    @Autowired
    TokenService tokenService;
    @Autowired
    UserRepository userRepository;
    @Autowired
    RefreshTokenRepository refreshTokenRepository;
    /** 서비스 Clock(Asia/Seoul). TokenService 가 만료 판정에 쓰는 것과 같은 기준으로 테스트 행의 시각을 만든다. */
    @Autowired
    Clock clock;


    private User user;

    @BeforeEach
    void setUp() {
        user = userRepository.save(User.builder()
                .username("revoke-it")
                .password("{noop}pw")
                .name("폐기")
                .nickname("revoke-it")
                .status(UserStatus.ACTIVE)
                .role("ROLE_USER")
                .build());
    }

    @AfterEach
    void tearDown() {
        refreshTokenRepository.deleteAll(tokensOf(user.getId()));
        userRepository.deleteById(user.getId());
    }

    @Test
    @DisplayName("이미 재발급에 쓴 토큰을 다시 내면 401 이고, 같은 family 의 최신 토큰도 폐기돼 이후 재발급도 실패한다")
    void reuse_revokesFamilyDurably() {
        TokenPair first = tokenService.issueTokenPair(user);
        TokenPair second = tokenService.refresh(first.refreshToken());

        assertThatThrownBy(() -> tokenService.refresh(first.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class);

        assertThat(tokensOf(user.getId())).allMatch(RefreshToken::isRevoked);
        assertThatThrownBy(() -> tokenService.refresh(second.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    @DisplayName("사용자가 ACTIVE 가 아니면 재발급은 401 이고, 그 family 의 토큰은 폐기된 채로 남는다")
    void inactiveUser_revokesFamilyDurably() {
        TokenPair pair = tokenService.issueTokenPair(user);
        ReflectionTestUtils.setField(user, "status", UserStatus.WITHDRAWN);
        user = userRepository.save(user);

        assertThatThrownBy(() -> tokenService.refresh(pair.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class);

        assertThat(tokensOf(user.getId())).isNotEmpty().allMatch(RefreshToken::isRevoked);
    }

    @Test
    @DisplayName("만료된 토큰은 401(만료)이고 폐기 시각이 기록된 채로 남는다")
    void expired_recordsRevocationDurably() throws Exception {
        String raw = "expired-raw-token";
        refreshTokenRepository.save(RefreshToken.builder()
                .userId(user.getId())
                .tokenHash(sha256(raw))
                .familyId("fam-expired")
                .issuedAt(LocalDateTime.now(clock).minusDays(15))
                .expiresAt(LocalDateTime.now(clock).minusDays(1))
                .build());

        assertThatThrownBy(() -> tokenService.refresh(raw)).isInstanceOf(ExpiredRefreshTokenException.class);

        assertThat(tokensOf(user.getId())).singleElement().matches(RefreshToken::isRevoked);
    }

    @Test
    @DisplayName("로그인 id 로그아웃은 그 사용자의 토큰만 폐기한다(다른 사용자 id 로는 폐기하지 않는다)")
    void revokeSession_onlyForSameUser() {
        TokenPair pair = tokenService.issueTokenPair(user);
        String familyId = tokensOf(user.getId()).getFirst().getFamilyId();

        tokenService.revokeSession(familyId, user.getId() + 1);
        assertThat(tokensOf(user.getId())).noneMatch(RefreshToken::isRevoked);

        tokenService.revokeSession(familyId, user.getId());
        assertThat(tokensOf(user.getId())).allMatch(RefreshToken::isRevoked);
        assertThatThrownBy(() -> tokenService.refresh(pair.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    @DisplayName("회원 탈퇴 등 사용자 단위 폐기는 그 사용자의 모든 로그인 토큰을 폐기한다")
    void revokeAllForUser_revokesEveryFamily() {
        tokenService.issueTokenPair(user);
        tokenService.issueTokenPair(user);

        tokenService.revokeAllForUser(user.getId());

        assertThat(tokensOf(user.getId())).hasSize(2).allMatch(RefreshToken::isRevoked);
    }

    @Test
    @DisplayName("로그아웃(리프레시 토큰)은 같은 family 의 최신 토큰까지 폐기한다")
    void revoke_revokesWholeFamily() {
        TokenPair first = tokenService.issueTokenPair(user);
        TokenPair second = tokenService.refresh(first.refreshToken());

        tokenService.revoke(first.refreshToken());

        assertThat(tokensOf(user.getId())).hasSize(2).allMatch(RefreshToken::isRevoked);
        assertThatThrownBy(() -> tokenService.refresh(second.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    private List<RefreshToken> tokensOf(Long userId) {
        return refreshTokenRepository.findAll().stream().filter(t -> t.getUserId().equals(userId)).toList();
    }

    private static String sha256(String value) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    }
}
