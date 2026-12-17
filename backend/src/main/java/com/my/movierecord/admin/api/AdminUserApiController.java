package com.my.movierecord.admin.api;

import com.my.movierecord.admin.service.AdminUserApiService;
import com.my.movierecord.api.generated.api.AdminApi;
import com.my.movierecord.api.generated.model.AdminUser;
import com.my.movierecord.api.generated.model.AdminUserStatus;
import com.my.movierecord.auth.api.ActiveUsers;
import com.my.movierecord.common.api.ApiController;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;

/**
 * 관리자 회원 관리 API({@code /api/admin/users}). 계약은 {@code api/openapi.yaml}이다.
 *
 * <p>관리자 권한은 {@code SecurityConfig}가 먼저 거르고, {@link AdminUserApiService}가 DB 의 현재 값으로 다시 확인한다.
 */
@RequiredArgsConstructor
@ApiController
public class AdminUserApiController implements AdminApi {

    private final AdminUserApiService adminUserApiService;

    @Override
    public ResponseEntity<List<AdminUser>> listAdminUsers(@Nullable List<AdminUserStatus> status) {
        // 여러 값 중 빈 값(status=&status=ACTIVE)은 변환기가 오류 없이 null 로 바꾼다. 모르는 값과 같이 400 으로 알린다.
        if (status != null && status.stream().anyMatch(Objects::isNull)) {
            throw new ConstraintViolationException("status has an empty value", Set.of());
        }
        return ResponseEntity.ok(adminUserApiService.list(status, ActiveUsers.currentUsername()));
    }

    @Override
    public ResponseEntity<AdminUser> approveUser(Long userId) {
        return ResponseEntity.ok(adminUserApiService.approve(userId, ActiveUsers.currentUsername()));
    }

    @Override
    public ResponseEntity<AdminUser> withdrawUser(Long userId) {
        return ResponseEntity.ok(adminUserApiService.withdraw(userId, ActiveUsers.currentUsername()));
    }

    @Override
    public ResponseEntity<AdminUser> restoreUser(Long userId) {
        return ResponseEntity.ok(adminUserApiService.restore(userId, ActiveUsers.currentUsername()));
    }
}
