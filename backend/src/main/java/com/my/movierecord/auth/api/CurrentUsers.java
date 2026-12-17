package com.my.movierecord.auth.api;

import com.my.movierecord.api.generated.model.CurrentUser;
import com.my.movierecord.auth.domain.User;

/** {@link User}를 스펙의 {@code CurrentUser}로 바꾼다. 인증 API 와 닉네임 변경 API 가 같은 본문을 준다. */
public final class CurrentUsers {

    private CurrentUsers() {
    }

    public static CurrentUser from(User user) {
        CurrentUser.RoleEnum role = "ROLE_ADMIN".equals(user.getRole())
                ? CurrentUser.RoleEnum.ADMIN : CurrentUser.RoleEnum.USER;
        return new CurrentUser(user.getId(), user.getUsername(), user.getDisplayNickname(), role)
                .provider(user.getProvider());
    }
}
