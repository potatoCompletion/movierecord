package com.my.movierecord.auth.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Date;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtProviderTest {

    private static final String SECRET = "test-secret-key-for-jwt-signing-1234567890";
    private static final long REFRESH_TTL = 1_209_600; // 14일
    private static final Clock SYSTEM = Clock.systemUTC();
    private static final Instant T0 = Instant.parse("2026-12-10T15:30:00Z");

    private final JwtProvider provider = new JwtProvider(SECRET, 900, REFRESH_TTL, SYSTEM);

    @Test
    @DisplayName("발급한 액세스 토큰을 파싱하면 클레임이 복원된다")
    void createAndParse_roundTrip() {
        String token = provider.createAccessToken("alice", 7L, "ROLE_USER", "앨리스", null);

        Optional<JwtProvider.AccessTokenClaims> parsed = provider.parseAccessToken(token);

        assertThat(parsed).isPresent();
        assertThat(parsed.get().username()).isEqualTo("alice");
        assertThat(parsed.get().userId()).isEqualTo(7L);
        assertThat(parsed.get().role()).isEqualTo("ROLE_USER");
        assertThat(parsed.get().nickname()).isEqualTo("앨리스");
    }

    @Test
    @DisplayName("만료된 토큰은 파싱 시 빈 값을 반환한다")
    void parse_expiredToken_returnsEmpty() {
        JwtProvider expiredProvider = new JwtProvider(SECRET, -1, REFRESH_TTL, SYSTEM);
        String expired = expiredProvider.createAccessToken("bob", 1L, "ROLE_USER", "밥", null);

        assertThat(provider.parseAccessToken(expired)).isEmpty();
    }

    @Test
    @DisplayName("변조된 토큰은 파싱 시 빈 값을 반환한다")
    void parse_tamperedToken_returnsEmpty() {
        String token = provider.createAccessToken("carol", 2L, "ROLE_USER", "캐롤", null);
        String tampered = token.substring(0, token.length() - 2) + (token.endsWith("a") ? "bb" : "aa");

        assertThat(provider.parseAccessToken(tampered)).isEmpty();
    }

    @Test
    @DisplayName("다른 시크릿으로 서명된 토큰은 검증에 실패한다")
    void parse_wrongSignature_returnsEmpty() {
        JwtProvider other = new JwtProvider("another-secret-key-totally-different-9876", 900, REFRESH_TTL, SYSTEM);
        String token = other.createAccessToken("dave", 3L, "ROLE_USER", "데이브", null);

        assertThat(provider.parseAccessToken(token)).isEmpty();
    }

    @Test
    @DisplayName("로그아웃용 로그인 id(sid)와 사용자 id 는 유효한 토큰과 최근 만료된 토큰에서 읽는다")
    void logoutSession_readsValidAndRecentlyExpired() {
        String valid = provider.createAccessToken("erin", 4L, "ROLE_USER", "에린", "fam-1");
        String expired = new JwtProvider(SECRET, -60, REFRESH_TTL, SYSTEM).createAccessToken("erin", 4L, "ROLE_USER", "에린", "fam-2");

        assertThat(provider.logoutSession(valid)).contains(new JwtProvider.LogoutSession("fam-1", 4L));
        assertThat(provider.logoutSession(expired)).contains(new JwtProvider.LogoutSession("fam-2", 4L));
        assertThat(provider.parseAccessToken(expired)).as("인증에는 여전히 쓰지 않는다").isEmpty();
    }

    @Test
    @DisplayName("만료된 지 리프레시 토큰 수명(14일)보다 오래된 토큰은 로그아웃에도 쓰지 않는다")
    void logoutSession_ignoresTooOldExpiredToken() {
        long fifteenDays = 15L * 24 * 60 * 60;
        String old = new JwtProvider(SECRET, -fifteenDays, REFRESH_TTL, SYSTEM)
                .createAccessToken("erin", 4L, "ROLE_USER", "에린", "fam-old");
        String almost = new JwtProvider(SECRET, -(REFRESH_TTL - 3600), REFRESH_TTL, SYSTEM)
                .createAccessToken("erin", 4L, "ROLE_USER", "에린", "fam-recent");

        assertThat(provider.logoutSession(old)).isEmpty();
        assertThat(provider.logoutSession(almost)).isPresent();
    }

    @Test
    @DisplayName("서명이 틀리거나 없는(alg=none) 토큰, sid·사용자 id 가 없는 토큰은 빈 값")
    void logoutSession_rejectsForgedUnsignedOrMissing() {
        String forged = new JwtProvider("another-secret-key-totally-different-9876", -1, REFRESH_TTL, SYSTEM)
                .createAccessToken("frank", 5L, "ROLE_USER", "프랭크", "fam-3");
        String unsigned = Jwts.builder()
                .subject("frank")
                .claim("userId", 5L)
                .claim("sid", "fam-3")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .compact();
        String withoutSid = provider.createAccessToken("frank", 5L, "ROLE_USER", "프랭크", null);
        String withoutUserId = signed(Map.of("sid", "fam-3"));

        assertThat(provider.logoutSession(forged)).isEmpty();
        assertThat(unsigned).endsWith(".");
        assertThat(provider.logoutSession(unsigned)).isEmpty();
        assertThat(provider.logoutSession(withoutSid)).isEmpty();
        assertThat(provider.logoutSession(withoutUserId)).isEmpty();
        assertThat(provider.logoutSession("not-a-jwt")).isEmpty();
    }

    @Test
    @DisplayName("클레임 타입이 다르면(sid 가 숫자, userId 가 문자열) 예외 없이 빈 값")
    void logoutSession_wrongClaimTypes_returnsEmpty() {
        assertThat(provider.logoutSession(signed(Map.of("sid", 123, "userId", 5L)))).isEmpty();
        assertThat(provider.logoutSession(signed(Map.of("sid", "fam-4", "userId", "five")))).isEmpty();
    }

    @Test
    @DisplayName("발급·만료 검사는 주입한 Clock 을 따른다: 발급 시각 + 액세스 TTL 까지만 인증에 쓴다")
    void accessToken_followsInjectedClock() {
        String token = providerAt(T0).createAccessToken("gina", 8L, "ROLE_USER", "지나", "fam-c");

        assertThat(providerAt(T0.plus(Duration.ofMinutes(14))).parseAccessToken(token)).isPresent();
        assertThat(providerAt(T0.plus(Duration.ofMinutes(16))).parseAccessToken(token)).isEmpty();
    }

    @Test
    @DisplayName("로그아웃 허용 한도(만료 뒤 리프레시 토큰 수명)도 주입한 Clock 기준이다")
    void logoutWindow_followsInjectedClock() {
        String token = providerAt(T0).createAccessToken("gina", 8L, "ROLE_USER", "지나", "fam-c");
        Instant expiry = T0.plusSeconds(900);

        assertThat(providerAt(expiry.plusSeconds(REFRESH_TTL - 60)).logoutSession(token))
                .contains(new JwtProvider.LogoutSession("fam-c", 8L));
        assertThat(providerAt(expiry.plusSeconds(REFRESH_TTL + 60)).logoutSession(token)).isEmpty();
    }

    /** 시간대는 결과에 영향이 없다(JWT 시각은 절대 시각). 서비스 Clock 과 같은 Asia/Seoul 로 둔다. */
    private static JwtProvider providerAt(Instant now) {
        return new JwtProvider(SECRET, 900, REFRESH_TTL, Clock.fixed(now, ZoneId.of("Asia/Seoul")));
    }

    /** 같은 시크릿으로 서명한, 클레임을 마음대로 넣은 토큰. */
    private static String signed(Map<String, Object> claims) {
        return Jwts.builder()
                .subject("frank")
                .claims(claims)
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }

    @Test
    @DisplayName("시크릿이 32바이트 미만이면 생성 시 예외로 fail-fast")
    void constructor_shortSecret_throws() {
        assertThatThrownBy(() -> new JwtProvider("too-short", 900, REFRESH_TTL, SYSTEM))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
    }
}
