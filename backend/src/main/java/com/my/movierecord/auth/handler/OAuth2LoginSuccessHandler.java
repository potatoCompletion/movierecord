package com.my.movierecord.auth.handler;

import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.service.AuthSessionService;
import com.my.movierecord.config.OAuth2RedirectProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * OAuth2 로그인 성공 처리. JSON 로그인과 같은 방식({@link AuthSessionService})으로 토큰을 발급해 쿠키로 내려주고, 설정의 고정 경로
 * ({@code app.auth.oauth2-redirect.success})로 보낸다. 요청 값으로 리다이렉트 대상을 정하지 않는다.
 */
@Component
@RequiredArgsConstructor
public class OAuth2LoginSuccessHandler implements AuthenticationSuccessHandler {

    private final AuthSessionService authSessionService;
    private final CookieUtil cookieUtil;
    private final OAuth2RedirectProperties redirects;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request,
                                        HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        String username = ((CustomUserPrincipal) authentication.getPrincipal()).getUsername();
        AuthSessionService.AuthSession session =
                authSessionService.establish(username, cookieUtil.readRefreshToken(request).orElse(null));
        cookieUtil.writeTokens(response, session.tokens());
        response.sendRedirect(redirects.success());
    }
}
