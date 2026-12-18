package com.my.movierecord.admin.service;

import com.my.movierecord.admin.exception.InvalidStatusTransitionException;
import com.my.movierecord.admin.exception.SelfSuspensionException;
import com.my.movierecord.admin.exception.UserNotFoundException;
import com.my.movierecord.api.generated.model.AdminUser;
import com.my.movierecord.api.generated.model.AdminUserStatus;
import com.my.movierecord.auth.api.ActiveUsers;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.TokenService;
import com.my.movierecord.config.TimeConfig;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 회원 관리 API({@code /api/admin/users})의 조회와 상태 변경.
 *
 * <p>상태 변경은 지금 상태를 조건에 넣은 UPDATE 한 번이다({@link UserRepository#changeStatusIfIn}). 조회한 값으로 판단하고
 * 저장하면 그 사이에 커밋된 다른 관리자의 처리를 덮어쓸 수 있다.
 *
 * <p>요청한 관리자는 {@link ActiveUsers}로 확정하고({@code GET /api/me}와 같은 기준) 역할도 DB 의 값으로 확인한다.
 */
@Service
@RequiredArgsConstructor
public class AdminUserApiService {

    private static final String ROLE_ADMIN = "ROLE_ADMIN";
    private static final ZoneId ZONE = ZoneId.of(TimeConfig.ZONE);

    private final ActiveUsers activeUsers;
    private final UserRepository userRepository;
    private final TokenService tokenService;

    /** @param statuses 가져올 상태. null 이면 이용 정지되지 않은 회원 전체 */
    @Transactional(readOnly = true)
    public List<AdminUser> list(@Nullable List<AdminUserStatus> statuses, @Nullable String adminUsername) {
        Long adminId = requireAdminId(adminUsername);
        List<UserStatus> wanted = statuses == null
                ? List.of(UserStatus.PENDING, UserStatus.ACTIVE)
                : statuses.stream().map(status -> UserStatus.valueOf(status.getValue())).toList();
        return userRepository.findAllForAdminByStatusIn(wanted).stream()
                .map(user -> toAdminUser(user, adminId))
                .toList();
    }

    @Transactional
    public AdminUser approve(Long userId, @Nullable String adminUsername) {
        return changeStatus(userId, EnumSet.of(UserStatus.PENDING), UserStatus.ACTIVE, requireAdminId(adminUsername));
    }

    /**
     * 이용 정지. 데이터는 지우지 않고 상태만 바꾸며 {@link #restore}로 되살릴 수 있다. 상태 변경과 리프레시 토큰 폐기를 한
     * 트랜잭션으로 묶는다. 어느 하나가 실패하면 둘 다 취소되고 오류로 응답한다.
     */
    @Transactional
    public AdminUser suspend(Long userId, @Nullable String adminUsername) {
        Long adminId = requireAdminId(adminUsername);
        if (adminId.equals(userId)) {
            throw new SelfSuspensionException();
        }
        AdminUser suspended = changeStatus(userId, EnumSet.of(UserStatus.PENDING, UserStatus.ACTIVE),
                UserStatus.SUSPENDED, adminId);
        tokenService.revokeAllForUser(userId);
        return suspended;
    }

    @Transactional
    public AdminUser restore(Long userId, @Nullable String adminUsername) {
        return changeStatus(userId, EnumSet.of(UserStatus.SUSPENDED), UserStatus.ACTIVE,
                requireAdminId(adminUsername));
    }

    private AdminUser changeStatus(Long userId, Set<UserStatus> from, UserStatus to, Long adminId) {
        boolean changed = userRepository.changeStatusIfIn(userId, from, to) == 1;
        User user = userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
        if (!changed) {
            throw new InvalidStatusTransitionException(userId, to);
        }
        return toAdminUser(user, adminId);
    }

    /** 액세스 토큰의 역할은 발급할 때 값이므로 DB 의 역할을 다시 본다. */
    private Long requireAdminId(@Nullable String username) {
        User requester = activeUsers.require(username);
        if (!ROLE_ADMIN.equals(requester.getRole())) {
            throw new AccessDeniedException("requester is not an admin");
        }
        return requester.getId();
    }

    /**
     * 엔티티에는 비밀번호 해시와 {@code providerId}가 있다. 응답에 실을 값만 하나씩 옮긴다. 다만 소셜 회원의 {@code username}은
     * 제공자 이름과 {@code providerId}로 만든 값이라({@code CustomOAuth2UserService}) 그 번호가 들어 있다. 화면은 보이지 않는다.
     */
    private static AdminUser toAdminUser(User user, Long adminId) {
        return new AdminUser(user.getId(), user.getUsername(), user.getDisplayNickname(),
                AdminUserStatus.fromValue(user.getStatus().name()),
                ROLE_ADMIN.equals(user.getRole()) ? AdminUser.RoleEnum.ADMIN : AdminUser.RoleEnum.USER,
                user.getProvider() == null ? null : AdminUser.ProviderEnum.fromValue(user.getProvider()),
                toOffset(user.getCreatedAt()), toOffset(user.getLastLoginAt()), user.getId().equals(adminId));
    }

    /** 저장된 일시는 서비스 시간대(Asia/Seoul)의 로컬 시각이다. */
    private static @Nullable OffsetDateTime toOffset(@Nullable LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.atZone(ZONE).toOffsetDateTime();
    }
}
