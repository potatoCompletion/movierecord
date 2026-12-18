package com.my.movierecord.auth.security;

import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 요청마다 {@code ACCESS_TOKEN} 쿠키의 JWT를 검증해, 유효하면 {@link CustomUserPrincipal} 기반
 * 인증을 SecurityContext 에 설정한다. 세션을 사용하지 않으므로(STATELESS) 매 요청 재구성한다.
 * 하위 컨트롤러의 {@code @AuthenticationPrincipal} 패턴은 그대로 동작한다.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtProvider jwtProvider;
    private final CookieUtil cookieUtil;

    public JwtAuthenticationFilter(JwtProvider jwtProvider, CookieUtil cookieUtil) {
        this.jwtProvider = jwtProvider;
        this.cookieUtil = cookieUtil;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            cookieUtil.readAccessToken(request)
                    .flatMap(jwtProvider::parseAccessToken)
                    // 회원 id 클레임이 없는 토큰은 인증에 쓰지 않는다(비로그인으로 본다). 탈퇴로 행이 지워진 뒤 같은 아이디로 새로
                    // 가입한 계정을 아이디만으로 구분할 수 없기 때문이다(ActiveUsers). 정상 클라이언트는 401 을 받고 재발급 한 번으로
                    // 회원 id 가 실린 새 토큰을 받는다.
                    .filter(claims -> claims.userId() != null)
                    .ifPresent(claims -> authenticate(claims, request));
        }
        filterChain.doFilter(request, response);
    }

    private void authenticate(JwtProvider.AccessTokenClaims claims, HttpServletRequest request) {
        CustomUserPrincipal principal = CustomUserPrincipal.fromAccessToken(
                claims.username(), claims.userId(), claims.nickname(), claims.role());
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
