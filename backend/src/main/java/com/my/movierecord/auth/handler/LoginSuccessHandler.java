package com.my.movierecord.auth.handler;

import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.service.AuthSessionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 폼 로그인({@code POST /login}) 성공 처리. 토큰을 발급해 httpOnly 쿠키로 내려준 뒤 기록 목록으로 리다이렉트한다.
 * 공통 처리는 {@link AuthSessionService}가 맡는다.
 */
@Component
@RequiredArgsConstructor
public class LoginSuccessHandler implements AuthenticationSuccessHandler {

    private final AuthSessionService authSessionService;
    private final CookieUtil cookieUtil;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request,
                                        HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        String username = ((CustomUserPrincipal) authentication.getPrincipal()).getUsername();
        AuthSessionService.AuthSession session =
                authSessionService.establish(username, cookieUtil.readRefreshToken(request).orElse(null));
        cookieUtil.writeTokens(response, session.tokens());
        response.sendRedirect("/records");
    }
}
