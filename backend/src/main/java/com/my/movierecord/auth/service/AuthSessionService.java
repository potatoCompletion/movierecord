package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.TokenPair;
import com.my.movierecord.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * 로그인 성공 후 공통 처리: 최근 로그인 시각 기록, 토큰 쌍 발급.
 *
 * <p>폼 로그인({@code LoginSuccessHandler}), OAuth2 로그인({@code OAuth2LoginSuccessHandler}), JSON 로그인
 * ({@code POST /api/auth/login})이 함께 쓴다. 쿠키를 응답에 쓰는 방법은 호출하는 쪽마다 달라 여기서 하지 않는다.
 */
@Service
@RequiredArgsConstructor
public class AuthSessionService {

    private final UserService userService;
    private final UserRepository userRepository;
    private final TokenService tokenService;

    /**
     * @param previousRefreshToken 요청에 실려 온 이전 리프레시 토큰. 있으면 새 쌍을 발급하기 전에 폐기해, 버려진 토큰이
     *                             만료까지 살아 있지 않게 한다. 쿠키 Path 때문에 {@code /api/auth/*} 요청에만 실려 온다.
     */
    public AuthSession establish(String username, @Nullable String previousRefreshToken) {
        if (previousRefreshToken != null) {
            tokenService.revoke(previousRefreshToken);
        }
        userService.recordLogin(username);
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalStateException("로그인 사용자를 찾을 수 없습니다: " + username));
        return new AuthSession(user, tokenService.issueTokenPair(user));
    }

    public record AuthSession(User user, TokenPair tokens) {
    }
}
