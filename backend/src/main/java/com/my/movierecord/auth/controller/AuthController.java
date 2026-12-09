package com.my.movierecord.auth.controller;

import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.security.JwtProvider;
import com.my.movierecord.auth.service.TokenService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * 서버 렌더링 화면의 로그아웃 대체 경로.
 *
 * <p>로그인·회원가입 화면은 SPA({@code /auth/login}, {@code /auth/signup}, nginx 가 서빙)로 옮겼고, 처리는 인증 API
 * ({@code POST /api/auth/login}, {@code POST /api/auth/signup})가 한다. 여기에는 {@code /js/logout.js}가 API 로그아웃에
 * 실패했을 때 제출하는 폼 대상만 남는다.
 */
@Controller
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final TokenService tokenService;
    private final CookieUtil cookieUtil;
    private final JwtProvider jwtProvider;

    /**
     * 로그아웃(서버 렌더링 화면용). 인증 쿠키를 모두 지우고 홈으로 리다이렉트한다. 리프레시 쿠키는 새 Path
     * ({@code /api/auth}), 이전 Path({@code /auth}) 둘 다 지운다.
     *
     * <p>리프레시 쿠키는 {@code Path=/api/auth}라 이 경로로는 오지 않는다. 헤더의 로그아웃 버튼은 {@code /js/logout.js}가 먼저
     * {@code POST /api/auth/logout}을 부르고, 이 엔드포인트는 그것이 실패할 때의 대체 경로다(SPA 도 같은 대체 경로를 쓴다).
     * 여기서는 액세스 토큰 쿠키({@code Path=/})의 로그인 id({@code sid})로 그 로그인의 리프레시 토큰을 서버에서 폐기한다.
     * 액세스 토큰이 만료됐어도 서명이 유효하면 받는다. 이전 Path 쿠키가 실려 오면(전환 직후) 그 토큰도 폐기한다.
     *
     * <p>토큰 회전({@code POST /auth/token/refresh})은 {@code POST /api/auth/refresh}로 옮겼다. 리프레시 쿠키가 더 이상 이 경로로
     * 오지 않고, 서버 렌더링 화면에서 부르는 코드도 없다.
     */
    @PostMapping("/logout")
    public String logout(HttpServletRequest request, HttpServletResponse response) {
        cookieUtil.readRefreshToken(request).ifPresent(tokenService::revoke);
        cookieUtil.readAccessToken(request)
                .flatMap(jwtProvider::sessionIdForLogout)
                .ifPresent(tokenService::revokeSession);
        cookieUtil.clearTokens(response);
        return "redirect:/";
    }
}
