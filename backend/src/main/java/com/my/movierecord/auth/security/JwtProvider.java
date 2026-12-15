package com.my.movierecord.auth.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Date;
import java.util.Optional;

/**
 * 액세스 토큰(JWT, HS256) 발급/검증.
 *
 * <p>서명 시크릿은 {@code app.jwt.secret} 환경변수로만 주입한다(하드코딩 금지).
 * 누락되거나 32바이트 미만이면 기동 시 예외로 fail-fast 한다.
 */
@Component
@Slf4j
public class JwtProvider {

    private static final String CLAIM_USER_ID = "userId";
    private static final String CLAIM_ROLE = "role";
    private static final String CLAIM_NICKNAME = "nickname";
    /** 이 액세스 토큰을 발급한 로그인(리프레시 토큰 family)의 id. 리프레시 쿠키가 실리지 않는 로그아웃 경로에서 쓴다. */
    private static final String CLAIM_SESSION_ID = "sid";

    private final SecretKey key;
    private final long accessTokenTtlSeconds;
    /** 로그아웃용으로 만료된 토큰을 받는 한도. 리프레시 토큰 수명보다 오래 지난 토큰의 로그인은 이미 끝났다. */
    private final Duration expiredLogoutWindow;
    /** 발급 시각·만료 검사 기준. JWT 의 iat·exp 는 시간대가 없는 절대 시각이라 Clock 의 시간대와 무관하다. */
    private final Clock clock;

    public JwtProvider(@Value("${app.jwt.secret}") String secret,
                       @Value("${app.jwt.access-token-ttl-seconds:900}") long accessTokenTtlSeconds,
                       @Value("${app.jwt.refresh-token-ttl-seconds:1209600}") long refreshTokenTtlSeconds,
                       Clock clock) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException(
                    "app.jwt.secret must be at least 32 bytes for HS256 (was " + keyBytes.length + ")");
        }
        this.key = Keys.hmacShaKeyFor(keyBytes);
        this.accessTokenTtlSeconds = accessTokenTtlSeconds;
        this.expiredLogoutWindow = Duration.ofSeconds(refreshTokenTtlSeconds);
        this.clock = clock;
    }

    public Duration accessTokenTtl() {
        return Duration.ofSeconds(accessTokenTtlSeconds);
    }

    /** @param sessionId 리프레시 토큰 family id(로그인 id). null 이면 클레임을 넣지 않는다(테스트에서 예전 토큰을 만들 때). */
    public String createAccessToken(String username, Long userId, String role, String nickname,
                                    @Nullable String sessionId) {
        Date now = Date.from(clock.instant());
        Date expiry = new Date(now.getTime() + accessTokenTtlSeconds * 1000);
        return Jwts.builder()
                .subject(username)
                .claim(CLAIM_USER_ID, userId)
                .claim(CLAIM_ROLE, role)
                .claim(CLAIM_NICKNAME, nickname)
                .claim(CLAIM_SESSION_ID, sessionId)
                .issuedAt(now)
                .expiration(expiry)
                .signWith(key)
                .compact();
    }

    /** 서명·만료가 유효하면 클레임을 반환하고, 그 외(만료/변조/형식오류)에는 빈 값을 반환한다. */
    public Optional<AccessTokenClaims> parseAccessToken(String token) {
        try {
            Claims claims = parser()
                    .parseSignedClaims(token)
                    .getPayload();
            Long userId = claims.get(CLAIM_USER_ID, Number.class) instanceof Number n ? n.longValue() : null;
            return Optional.of(new AccessTokenClaims(
                    claims.getSubject(),
                    userId,
                    claims.get(CLAIM_ROLE, String.class),
                    claims.get(CLAIM_NICKNAME, String.class)));
        } catch (JwtException | IllegalArgumentException e) {
            log.debug("액세스 토큰 검증 실패: {}", e.toString());
            return Optional.empty();
        }
    }

    /**
     * 로그아웃용: 서명이 유효한 토큰의 로그인 id({@code sid})와 사용자 id 를 돌려준다. 인증에는 쓰지 않는다.
     *
     * <p>액세스 토큰이 만료된 뒤 로그아웃해도 그 로그인을 끝낼 수 있게 만료된 토큰도 받는다. 서명 검증 뒤에 만료를 검사하므로 만료
     * 예외의 클레임도 검증된 값이다. 다만 만료된 지 리프레시 토큰 수명보다 오래된 토큰은 받지 않는다. 서명이 없거나 틀린 토큰,
     * 형식 오류, 클레임 타입이 다른 토큰, {@code sid}·사용자 id 가 없는 토큰(이 클레임 도입 전 발급)은 빈 값이다.
     */
    public Optional<LogoutSession> logoutSession(String token) {
        try {
            Claims claims;
            try {
                claims = parser().parseSignedClaims(token).getPayload();
            } catch (ExpiredJwtException e) {
                claims = e.getClaims();
                if (expiredTooLongAgo(claims.getExpiration())) {
                    log.debug("로그아웃용 액세스 토큰이 너무 오래전에 만료됨");
                    return Optional.empty();
                }
            }
            String sessionId = claims.get(CLAIM_SESSION_ID, String.class);
            Long userId = claims.get(CLAIM_USER_ID, Number.class) instanceof Number n ? n.longValue() : null;
            if (sessionId == null || sessionId.isBlank() || userId == null) {
                return Optional.empty();
            }
            return Optional.of(new LogoutSession(sessionId, userId));
        } catch (JwtException | IllegalArgumentException e) {
            log.debug("로그아웃용 액세스 토큰 검증 실패: {}", e.toString());
            return Optional.empty();
        }
    }

    private JwtParser parser() {
        return Jwts.parser().verifyWith(key).clock(() -> Date.from(clock.instant())).build();
    }

    private boolean expiredTooLongAgo(@Nullable Date expiration) {
        return expiration == null || expiration.toInstant().plus(expiredLogoutWindow).isBefore(clock.instant());
    }

    /** 로그아웃할 로그인. {@code sessionId}는 리프레시 토큰 family id 다. */
    public record LogoutSession(String sessionId, Long userId) {
    }

    public record AccessTokenClaims(String username, Long userId, String role, String nickname) {
    }
}
