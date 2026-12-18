package com.my.movierecord.auth.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * 소셜 첫 가입의 만 14세 확인을 기다리는 동안 제공자 식별자를 담아 두는 서명 쿠키({@code SOCIAL_SIGNUP}).
 *
 * <p>서버는 아무것도 저장하지 않는다(DB·세션 없음). 소셜 로그인 콜백이 처음 온 사용자를 만나면 이 쿠키를 설정하고, 확인을 받은
 * {@code POST /api/auth/social-signup}이 쿠키를 검증해 계정을 만든 뒤 지운다. 담는 값은 제공자 이름, 제공자 식별자, 만료 시각뿐이고
 * 이름·이메일은 없다.
 *
 * <ul>
 *   <li>형식: {@code base64url(provider \n providerId \n 만료 epoch 초) . base64url(HMAC-SHA256)}.</li>
 *   <li>서명 키는 JWT 시크릿에서 용도 문자열로 따로 만든다. 같은 시크릿을 쓰는 다른 서명 쿠키({@code OAUTH2_AUTH_REQUEST})의 값이 이
 *       쿠키로 통하지 않게 한다.</li>
 *   <li>만료는 값 안의 시각으로 다시 본다. 브라우저의 Max-Age 만 믿지 않는다.</li>
 *   <li>HttpOnly(스크립트가 식별자를 읽을 수 없다), Secure(운영), SameSite=Lax, Path 는 가입 API 하나로 좁힌다.</li>
 * </ul>
 */
@Component
public class SocialSignupCookie {

    public static final String COOKIE_NAME = "SOCIAL_SIGNUP";
    static final String PATH = "/api/auth/social-signup";
    static final Duration MAX_AGE = Duration.ofMinutes(10);

    private static final Set<String> PROVIDERS = Set.of("GOOGLE", "NAVER");
    private static final String KEY_PURPOSE = "movierecord/social-signup-cookie/v1";
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String SAME_SITE = "Lax";
    private static final char SIGNATURE_SEPARATOR = '.';
    private static final String FIELD_SEPARATOR = "\n";
    private static final int MAX_PROVIDER_ID_LENGTH = 255;

    private final SecretKeySpec signingKey;
    private final boolean secure;
    private final Clock clock;

    public SocialSignupCookie(@Value("${app.jwt.secret}") String secret,
                              @Value("${app.cookie.secure:false}") boolean secure,
                              Clock clock) {
        this.signingKey = new SecretKeySpec(
                hmac(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM),
                        KEY_PURPOSE.getBytes(StandardCharsets.UTF_8)),
                HMAC_ALGORITHM);
        this.secure = secure;
        this.clock = clock;
    }

    /** 확인을 기다리는 소셜 가입. */
    public record PendingSocialSignup(String provider, String providerId) {
    }

    /** @throws IllegalArgumentException 모르는 제공자이거나 식별자가 비었거나 너무 길거나 제어 문자가 있을 때 */
    public ResponseCookie issue(String provider, String providerId) {
        if (!isValid(provider, providerId)) {
            throw new IllegalArgumentException("invalid social identity");
        }
        long expiresAt = clock.instant().plus(MAX_AGE).getEpochSecond();
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                String.join(FIELD_SEPARATOR, provider, providerId, Long.toString(expiresAt))
                        .getBytes(StandardCharsets.UTF_8));
        return cookie(payload + SIGNATURE_SEPARATOR + sign(payload), MAX_AGE);
    }

    public ResponseCookie clearing() {
        return cookie("", Duration.ZERO);
    }

    /** 서명이 맞고 만료되지 않은 값만 돌려준다. 없거나 형식이 깨졌거나 서명이 틀리거나 만료됐으면 비어 있다. */
    public Optional<PendingSocialSignup> read(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        int separator = raw.lastIndexOf(SIGNATURE_SEPARATOR);
        if (separator < 0) {
            return Optional.empty();
        }
        String payload = raw.substring(0, separator);
        if (!MessageDigest.isEqual(sign(payload).getBytes(StandardCharsets.US_ASCII),
                raw.substring(separator + 1).getBytes(StandardCharsets.US_ASCII))) {
            return Optional.empty();
        }
        try {
            String[] fields = new String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8)
                    .split(FIELD_SEPARATOR, -1);
            if (fields.length != 3 || !isValid(fields[0], fields[1])) {
                return Optional.empty();
            }
            if (!clock.instant().isBefore(Instant.ofEpochSecond(Long.parseLong(fields[2])))) {
                return Optional.empty();
            }
            return Optional.of(new PendingSocialSignup(fields[0], fields[1]));
        } catch (IllegalArgumentException e) {
            // Base64 디코딩 실패, 숫자 형식 오류(NumberFormatException 포함)
            return Optional.empty();
        }
    }

    private static boolean isValid(@Nullable String provider, @Nullable String providerId) {
        return provider != null && PROVIDERS.contains(provider)
                && providerId != null && !providerId.isBlank() && providerId.length() <= MAX_PROVIDER_ID_LENGTH
                && providerId.chars().noneMatch(Character::isISOControl);
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE_NAME, value)
                .httpOnly(true)
                .secure(secure)
                .path(PATH)
                .maxAge(maxAge)
                .sameSite(SAME_SITE)
                .build();
    }

    private String sign(String payload) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(hmac(signingKey, payload.getBytes(StandardCharsets.US_ASCII)));
    }

    private static byte[] hmac(SecretKeySpec key, byte[] data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(key);
            return mac.doFinal(data);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Cannot sign social signup cookie", ex);
        }
    }
}
