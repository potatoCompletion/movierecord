package com.my.movierecord.auth.security;

import com.my.movierecord.auth.security.SocialSignupCookie.PendingSocialSignup;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.ResponseCookie;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SocialSignupCookieTest {

    private static final String SECRET = "test-secret-for-social-signup-cookie-32b+";
    private static final Instant NOW = Instant.parse("2026-12-18T00:00:00Z");

    private final SocialSignupCookie cookie = at(NOW, SECRET);

    @Test
    @DisplayName("설정한 값을 그대로 읽는다. 쿠키 속성은 HttpOnly, Lax, 가입 API 경로, 10분이다")
    void roundTrip() {
        ResponseCookie issued = cookie.issue("NAVER", "AbC+/=_naver-id");

        assertThat(issued.getName()).isEqualTo("SOCIAL_SIGNUP");
        assertThat(issued.isHttpOnly()).isTrue();
        assertThat(issued.getSameSite()).isEqualTo("Lax");
        assertThat(issued.getPath()).isEqualTo("/api/auth/social-signup");
        assertThat(issued.getMaxAge()).isEqualTo(Duration.ofMinutes(10));
        assertThat(cookie.read(issued.getValue())).contains(new PendingSocialSignup("NAVER", "AbC+/=_naver-id"));
    }

    @Test
    @DisplayName("Secure 설정을 따른다")
    void secureFlag() {
        SocialSignupCookie secure = new SocialSignupCookie(SECRET, true, Clock.fixed(NOW, ZoneOffset.UTC));
        assertThat(secure.issue("GOOGLE", "1").isSecure()).isTrue();
        assertThat(secure.clearing().isSecure()).isTrue();
        assertThat(secure.clearing().getMaxAge()).isZero();
    }

    @Test
    @DisplayName("10분이 지나면 읽지 않는다(브라우저 Max-Age 만 믿지 않는다)")
    void expires() {
        String value = cookie.issue("GOOGLE", "g-1").getValue();

        assertThat(at(NOW.plusSeconds(599), SECRET).read(value)).isPresent();
        assertThat(at(NOW.plusSeconds(600), SECRET).read(value)).isEmpty();
    }

    @Test
    @DisplayName("서명을 바꾸거나 값을 바꾸거나 다른 키로 서명한 쿠키는 읽지 않는다")
    void tampered() {
        String value = cookie.issue("GOOGLE", "g-1").getValue();
        int dot = value.lastIndexOf('.');
        String otherPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("GOOGLE\ng-2\n" + NOW.plusSeconds(600).getEpochSecond()).getBytes(StandardCharsets.UTF_8));

        assertThat(cookie.read(value + "A")).isEmpty();
        assertThat(cookie.read(otherPayload + value.substring(dot))).isEmpty();
        assertThat(at(NOW, "another-secret-for-social-signup-32b+").read(value)).isEmpty();
        assertThat(cookie.read(null)).isEmpty();
        assertThat(cookie.read("")).isEmpty();
        assertThat(cookie.read("no-separator")).isEmpty();
        assertThat(cookie.read("%%%.%%%")).isEmpty();
    }

    /** 같은 JWT 시크릿을 쓰는 다른 서명 쿠키(OAUTH2_AUTH_REQUEST, 시크릿으로 바로 서명)의 값이 이 쿠키로 통하지 않는다. */
    @Test
    @DisplayName("JWT 시크릿으로 바로 서명한 값은 받지 않는다(용도별 키)")
    void rawSecretSignatureRejected() throws Exception {
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("GOOGLE\ng-1\n" + NOW.plusSeconds(600).getEpochSecond()).getBytes(StandardCharsets.UTF_8));
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.US_ASCII)));

        assertThat(cookie.read(payload + "." + signature)).isEmpty();
    }

    @ParameterizedTest(name = "[{0}] [{1}]")
    @CsvSource(value = {"KAKAO, id", "google, id", "GOOGLE, ''", "NULL, id"}, nullValues = "NULL")
    @DisplayName("모르는 제공자나 빈 식별자로는 만들지 않는다")
    void invalidIdentity(String provider, String providerId) {
        assertThatThrownBy(() -> cookie.issue(provider, providerId)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("너무 길거나 줄바꿈이 있는 식별자로는 만들지 않는다")
    void invalidProviderId() {
        assertThatThrownBy(() -> cookie.issue("GOOGLE", "a".repeat(256))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cookie.issue("GOOGLE", "a\nb")).isInstanceOf(IllegalArgumentException.class);
    }

    private static SocialSignupCookie at(Instant now, String secret) {
        return new SocialSignupCookie(secret, false, Clock.fixed(now, ZoneOffset.UTC));
    }
}
