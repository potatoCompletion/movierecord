package com.my.movierecord.config;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * OAuth2 로그인 성공·실패 후 리다이렉트할 경로. 기본값은 서버 렌더링 로그인 화면 기준의 현재 동작이다.
 * SPA 로그인 화면으로 바꿀 때(예: {@code /auth/callback}, {@code /auth/callback?error=account_pending}) 이 설정만 바꾼다.
 *
 * <p>open redirect 방지: 값은 설정에서만 오고 요청(쿼리·헤더·Referer)에서 받지 않는다. 같은 오리진의 경로만 허용하도록
 * {@code /}로 시작하고 {@code //}·{@code /\}로 시작하지 않으며 공백·제어 문자가 없는 값만 받는다. 어기면 기동이 실패한다.
 *
 * @param success   로그인 성공(토큰 쿠키 발급 후)
 * @param pending   관리자 승인 대기 계정
 * @param withdrawn 탈퇴한 계정
 * @param cancelled 사용자가 소셜 로그인 동의 화면에서 취소({@code access_denied})
 * @param failed    그 밖의 실패
 */
@Validated
@ConfigurationProperties("app.auth.oauth2-redirect")
public record OAuth2RedirectProperties(
        @NotNull @Pattern(regexp = SAME_ORIGIN_PATH) String success,
        @NotNull @Pattern(regexp = SAME_ORIGIN_PATH) String pending,
        @NotNull @Pattern(regexp = SAME_ORIGIN_PATH) String withdrawn,
        @NotNull @Pattern(regexp = SAME_ORIGIN_PATH) String cancelled,
        @NotNull @Pattern(regexp = SAME_ORIGIN_PATH) String failed) {

    /** {@code /}로 시작하고 두 번째 문자가 {@code /}·{@code \}가 아니며, 공백·제어 문자·백슬래시가 없는 경로. */
    static final String SAME_ORIGIN_PATH = "^/(?![/\\\\])[^\\s\\\\\\p{Cntrl}]*$";
}
