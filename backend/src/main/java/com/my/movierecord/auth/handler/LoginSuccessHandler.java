package com.my.movierecord.auth.handler;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.TokenPair;
import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.service.TokenService;
import com.my.movierecord.auth.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 폼 로그인 성공 처리. 최근 로그인 시각을 기록하고, 액세스/리프레시 토큰을 발급해
 * httpOnly 쿠키로 내려준 뒤 기록 목록으로 리다이렉트한다.
 */
@Component
@RequiredArgsConstructor
public class LoginSuccessHandler implements AuthenticationSuccessHandler {

    private final UserService userService;
    private final UserRepository userRepository;
    private final TokenService tokenService;
    private final CookieUtil cookieUtil;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request,
                                        HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        String username = ((CustomUserPrincipal) authentication.getPrincipal()).getUsername();
        userService.recordLogin(username);
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalStateException("로그인 사용자를 찾을 수 없습니다: " + username));
        TokenPair tokens = tokenService.issueTokenPair(user);
        cookieUtil.writeTokens(response, tokens);
        response.sendRedirect("/records");
    }
}
