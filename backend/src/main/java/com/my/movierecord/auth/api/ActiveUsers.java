package com.my.movierecord.auth.api;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.common.api.UnauthenticatedException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

/**
 * JSON API 가 요청한 사용자를 확정하는 한 가지 기준. 액세스 토큰의 사용자를 DB 에서 다시 읽고, 없거나 {@code ACTIVE}가 아니면
 * 비로그인으로 본다. 액세스 토큰은 이용 정지·탈퇴 뒤에도 만료까지 유효하므로 인증 정보만으로는 판단하지 않는다.
 *
 * <p>탈퇴하면 계정 행이 지워지고 같은 아이디로 다시 가입할 수 있다. 그래서 액세스 토큰에 회원 id 가 있으면 DB 의 id 와도 맞아야 한다.
 * 탈퇴한 회원의 남은 토큰이 같은 아이디의 새 계정으로 통하지 않는다.
 */
@Component
@RequiredArgsConstructor
public class ActiveUsers {

    private final UserRepository userRepository;

    /** 인증 정보의 아이디. 비로그인이면 null. DB 는 보지 않는다. */
    public static @Nullable String currentUsername() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof UserDetails principal
                ? principal.getUsername()
                : null;
    }

    public Optional<User> find(@Nullable String username) {
        return Optional.ofNullable(username)
                .flatMap(userRepository::findByUsername)
                .filter(user -> user.getStatus() == UserStatus.ACTIVE)
                .filter(ActiveUsers::matchesTokenUserId);
    }

    /**
     * 액세스 토큰으로 인증했으면 토큰의 회원 id 가 DB 의 id 와 같은지. 회원 id 가 없는 토큰은 {@code JwtAuthenticationFilter}가
     * 인증에 쓰지 않으므로 여기 오지 않는다. 토큰 밖의 주체(소셜 로그인 처리 중의 주체 등)는 아이디로만 판단한다.
     */
    public static boolean matchesTokenUserId(User user) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof CustomUserPrincipal principal
                && principal.getUserId() != null) {
            return principal.getUserId().equals(user.getId());
        }
        return true;
    }

    /** @throws UnauthenticatedException 로그인하지 않았거나, 사용자가 없거나 활성 상태가 아닐 때(401) */
    public User require(@Nullable String username) {
        return find(username)
                .orElseThrow(() -> new UnauthenticatedException("no active user for this request"));
    }
}
