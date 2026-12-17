package com.my.movierecord.auth.api;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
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
 * 비로그인으로 본다. 액세스 토큰은 탈퇴한 뒤에도 만료까지 유효하므로 인증 정보만으로는 판단하지 않는다.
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
                .filter(user -> user.getStatus() == UserStatus.ACTIVE);
    }

    /** @throws UnauthenticatedException 로그인하지 않았거나, 사용자가 없거나 활성 상태가 아닐 때(401) */
    public User require(@Nullable String username) {
        return find(username)
                .orElseThrow(() -> new UnauthenticatedException("no active user for this request"));
    }
}
