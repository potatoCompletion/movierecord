package com.my.movierecord.config;

import com.my.movierecord.common.web.SameOriginPaths;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * OAuth2 로그인 성공·실패 후 리다이렉트할 경로. 실패는 SPA 로그인 화면({@code /auth/login})의 안내 쿼리
 * ({@code ?disabled}, {@code ?suspended}, {@code ?error})로 보내고, 성공은 감상평 목록({@code /records}, SPA 화면)으로 보낸다.
 * 토큰 쿠키는 이 리다이렉트 응답에 이미 실려 있으므로 별도 콜백 화면이 필요 없다.
 *
 * <p>open redirect 방지: 값은 설정에서만 오고 요청(쿼리·헤더·Referer)에서 받지 않는다. 같은 오리진의 경로만 허용하도록
 * {@link SameOriginPaths} 규칙을 지키는 값만 받는다. 어기면 기동이 실패한다.
 *
 * @param success   로그인 성공(토큰 쿠키 발급 후)
 * @param pending   관리자 승인 대기 계정
 * @param suspended 이용 정지된 계정
 * @param socialSignup 처음 로그인한 소셜 사용자(계정을 만들기 전 만 14세 확인, 서명 쿠키 {@code SOCIAL_SIGNUP}을 함께 설정)
 * @param cancelled 사용자가 소셜 로그인 동의 화면에서 취소({@code access_denied})
 * @param failed    그 밖의 실패
 */
@Validated
@ConfigurationProperties("app.auth.oauth2-redirect")
public record OAuth2RedirectProperties(
        @NotNull @Pattern(regexp = SameOriginPaths.REGEX) String success,
        @NotNull @Pattern(regexp = SameOriginPaths.REGEX) String pending,
        @NotNull @Pattern(regexp = SameOriginPaths.REGEX) String suspended,
        @NotNull @Pattern(regexp = SameOriginPaths.REGEX) String socialSignup,
        @NotNull @Pattern(regexp = SameOriginPaths.REGEX) String cancelled,
        @NotNull @Pattern(regexp = SameOriginPaths.REGEX) String failed) {
}
