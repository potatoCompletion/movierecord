package com.my.movierecord.admin.api;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code GET /api/admin/users}: 권한, 상태 필터, 순서, 응답에 싣는 값과 싣지 않는 값. */
class AdminUserListApiTest extends AdminUserApiTestSupport {

    // ===== 권한 =====

    @Test
    void 비로그인은_401() throws Exception {
        mockMvc.perform(get(USERS_URL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void 일반_사용자는_403() throws Exception {
        User member = saveMember("au_member", UserStatus.ACTIVE);

        mockMvc.perform(as(member, get(USERS_URL)))
                .andExpect(status().isForbidden())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void 탈퇴한_관리자의_남은_토큰은_401() throws Exception {
        User withdrawnAdmin = saveUser("au_gone", UserStatus.WITHDRAWN, "ROLE_ADMIN", LocalDateTime.now());

        mockMvc.perform(as(withdrawnAdmin, get(USERS_URL)))
                .andExpect(status().isUnauthorized())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void 없는_사용자의_토큰은_401() throws Exception {
        User deleted = saveUser("au_deleted", UserStatus.ACTIVE, "ROLE_ADMIN", LocalDateTime.now());
        userRepository.delete(deleted);

        mockMvc.perform(as(deleted, get(USERS_URL)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    /** 액세스 토큰의 역할은 발급할 때 값이다. 그 뒤 DB 에서 관리자가 아니게 됐으면 회원 정보를 주지 않는다. */
    @Test
    void 토큰은_관리자여도_DB_의_역할이_관리자가_아니면_403() throws Exception {
        jdbcTemplate.update("update users set role = 'ROLE_USER' where id = ?", admin.getId());

        mockMvc.perform(as(admin, get(USERS_URL)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    // ===== 필터와 순서 =====

    @Test
    void status_가_없으면_탈퇴하지_않은_회원을_관리자_승인대기_활성_순으로_준다() throws Exception {
        saveStatusSamples();

        mockMvc.perform(as(admin, get(USERS_URL)))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$[*].username", contains(
                        "au_admin", "au_pending_new", "au_pending_old", "au_active_new", "au_active_old")));
    }

    /** 새 API 의 기본 순서가 서버 렌더링 화면의 목록과 같은지 같은 데이터로 본다. */
    @Test
    void 기본_목록은_서버_렌더링_화면의_순서와_같다() throws Exception {
        saveStatusSamples();
        List<String> screenOrder = userRepository.findAllForAdmin(UserStatus.WITHDRAWN).stream()
                .map(User::getUsername).toList();

        mockMvc.perform(as(admin, get(USERS_URL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].username", contains(screenOrder.toArray())));
    }

    @Test
    void status_하나로_거른다() throws Exception {
        saveStatusSamples();

        mockMvc.perform(as(admin, get(USERS_URL).param("status", "PENDING")))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$[*].username", contains("au_pending_new", "au_pending_old")));
    }

    @Test
    void status_를_여러_개_받으면_합쳐서_주고_탈퇴_회원은_뒤에_둔다() throws Exception {
        saveStatusSamples();

        mockMvc.perform(as(admin, get(USERS_URL).param("status", "WITHDRAWN", "PENDING")))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$[*].username", contains(
                        "au_pending_new", "au_pending_old",
                        "au_withdrawn_new", "au_withdrawn_admin", "au_withdrawn_old")));
    }

    @Test
    void 가입_시각이_같은_회원도_순서가_정해져_있다() throws Exception {
        LocalDateTime same = LocalDateTime.of(2026, 5, 1, 12, 0);
        saveUser("au_first", UserStatus.WITHDRAWN, "ROLE_USER", same);
        saveUser("au_second", UserStatus.WITHDRAWN, "ROLE_USER", same);
        saveUser("au_third", UserStatus.WITHDRAWN, "ROLE_USER", same);

        mockMvc.perform(as(admin, get(USERS_URL).param("status", "WITHDRAWN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].username", contains("au_third", "au_second", "au_first")));
    }

    @Test
    void 조건에_맞는_회원이_없으면_빈_목록() throws Exception {
        mockMvc.perform(as(admin, get(USERS_URL).param("status", "WITHDRAWN")))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @ParameterizedTest(name = "?{0}")
    @ValueSource(strings = {"status=DELETED", "status=active", "status=", "status=ACTIVE&status=DELETED",
            "status=&status=ACTIVE", "status=&status="})
    void 모르는_status_는_400(String query) throws Exception {
        mockMvc.perform(as(admin, get(USERS_URL + "?" + query)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    // ===== 응답 =====

    @Test
    void 응답_필드와_일시_형식() throws Exception {
        User social = save(User.builder()
                .username("au_social").password(STORED_PASSWORD).name("소셜이름")
                .status(UserStatus.ACTIVE).role("ROLE_USER")
                .provider("GOOGLE").providerId(STORED_PROVIDER_ID)
                .build(), LocalDateTime.of(2026, 12, 9, 21, 30));
        jdbcTemplate.update("update users set last_login_at = ? where id = ?",
                LocalDateTime.of(2026, 12, 10, 0, 5, 7), social.getId());

        String social0 = "$[?(@.username == 'au_social')]";
        String admin0 = "$[?(@.username == 'au_admin')]";
        mockMvc.perform(as(admin, get(USERS_URL)))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath(social0 + ".id", contains(social.getId().intValue())))
                // 저장된 닉네임이 없으면 아이디
                .andExpect(jsonPath(social0 + ".nickname", contains("au_social")))
                .andExpect(jsonPath(social0 + ".name", contains("소셜이름")))
                .andExpect(jsonPath(social0 + ".status", contains("ACTIVE")))
                .andExpect(jsonPath(social0 + ".role", contains("USER")))
                .andExpect(jsonPath(social0 + ".provider", contains("GOOGLE")))
                .andExpect(jsonPath(social0 + ".createdAt", contains("2026-12-09T21:30:00+09:00")))
                .andExpect(jsonPath(social0 + ".lastLoginAt", contains("2026-12-10T00:05:07+09:00")))
                .andExpect(jsonPath(social0 + ".self", contains(false)))
                .andExpect(jsonPath(admin0 + ".nickname", contains("별명_au_admin")))
                .andExpect(jsonPath(admin0 + ".role", contains("ADMIN")))
                .andExpect(jsonPath(admin0 + ".provider", contains(nullValue())))
                .andExpect(jsonPath(admin0 + ".lastLoginAt", contains(nullValue())))
                .andExpect(jsonPath(admin0 + ".self", contains(true)));
    }

    @Test
    void 비밀번호와_소셜_식별자는_싣지_않는다() throws Exception {
        save(User.builder()
                .username("au_naver").password(STORED_PASSWORD).name("이름")
                .status(UserStatus.ACTIVE).role("ROLE_USER")
                .provider("NAVER").providerId(STORED_PROVIDER_ID)
                .build(), LocalDateTime.of(2026, 3, 1, 9, 0));

        String body = mockMvc.perform(as(admin, get(USERS_URL).param("status", "ACTIVE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].keys()", containsInAnyOrder("id", "username", "nickname", "name", "status",
                        "role", "provider", "createdAt", "lastLoginAt", "self")))
                .andExpect(jsonPath("$[1].keys()", containsInAnyOrder("id", "username", "nickname", "name", "status",
                        "role", "provider", "createdAt", "lastLoginAt", "self")))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("NAVER").doesNotContain(STORED_PASSWORD, STORED_PROVIDER_ID);
    }

    /** 저장 순서와 기대 순서가 겹치지 않게 섞어 저장한다. */
    private void saveStatusSamples() {
        saveUser("au_withdrawn_old", UserStatus.WITHDRAWN, "ROLE_USER", LocalDateTime.of(2026, 1, 10, 9, 0));
        saveUser("au_active_new", UserStatus.ACTIVE, "ROLE_USER", LocalDateTime.of(2026, 6, 1, 9, 0));
        saveUser("au_pending_old", UserStatus.PENDING, "ROLE_USER", LocalDateTime.of(2026, 2, 1, 9, 0));
        saveUser("au_withdrawn_new", UserStatus.WITHDRAWN, "ROLE_USER", LocalDateTime.of(2026, 7, 1, 9, 0));
        saveUser("au_withdrawn_admin", UserStatus.WITHDRAWN, "ROLE_ADMIN", LocalDateTime.of(2026, 4, 1, 9, 0));
        saveUser("au_pending_new", UserStatus.PENDING, "ROLE_USER", LocalDateTime.of(2026, 3, 1, 9, 0));
        saveUser("au_active_old", UserStatus.ACTIVE, "ROLE_USER", LocalDateTime.of(2026, 1, 5, 9, 0));
    }
}
