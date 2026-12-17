package com.my.movierecord.admin.api;

import com.my.movierecord.auth.domain.RefreshToken;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.TokenPair;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.security.CookieUtil;
import jakarta.servlet.http.Cookie;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code POST /api/admin/users/{id}/approve|withdraw|restore}. 저장 결과는 DB 에서 다시 읽어 확인한다. */
class AdminUserStatusApiTest extends AdminUserApiTestSupport {

    // ===== 권한 =====

    @ParameterizedTest
    @ValueSource(strings = {"approve", "withdraw", "restore"})
    void 비로그인은_401(String action) throws Exception {
        User target = saveMember("au_target", startStatusOf(action));

        mockMvc.perform(withCsrf(post(url(target, action))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        assertThat(storedStatus(target)).isEqualTo(startStatusOf(action));
    }

    @ParameterizedTest
    @ValueSource(strings = {"approve", "withdraw", "restore"})
    void 일반_사용자는_403(String action) throws Exception {
        User target = saveMember("au_target", startStatusOf(action));
        User member = saveMember("au_member", UserStatus.ACTIVE);

        mockMvc.perform(withCsrf(as(member, post(url(target, action)))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        assertThat(storedStatus(target)).isEqualTo(startStatusOf(action));
    }

    @ParameterizedTest
    @ValueSource(strings = {"approve", "withdraw", "restore"})
    void 탈퇴한_관리자의_남은_토큰은_401(String action) throws Exception {
        User target = saveMember("au_target", startStatusOf(action));
        jdbcTemplate.update("update users set status = 'WITHDRAWN' where id = ?", admin.getId());

        mockMvc.perform(withCsrf(as(admin, post(url(target, action)))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        assertThat(storedStatus(target)).isEqualTo(startStatusOf(action));
    }

    @ParameterizedTest
    @ValueSource(strings = {"approve", "withdraw", "restore"})
    void CSRF_토큰이_없으면_403(String action) throws Exception {
        User target = saveMember("au_target", startStatusOf(action));

        mockMvc.perform(as(admin, post(url(target, action))))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        assertThat(storedStatus(target)).isEqualTo(startStatusOf(action));
    }

    // ===== 대상 =====

    @ParameterizedTest
    @ValueSource(strings = {"approve", "withdraw", "restore"})
    void 없는_회원은_404(String action) throws Exception {
        mockMvc.perform(withCsrf(as(admin, post(USERS_URL + "/999999999/" + action))))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
    }

    static Stream<Arguments> actionsAndInvalidIds() {
        return Stream.of("approve", "withdraw", "restore")
                .flatMap(action -> Stream.of("abc", "1.5", "0", "-1", "99999999999999999999")
                        .map(id -> Arguments.of(action, id)));
    }

    @ParameterizedTest(name = "{1}/{0}")
    @MethodSource("actionsAndInvalidIds")
    void 숫자가_아니거나_범위_밖인_id_는_400(String action, String id) throws Exception {
        mockMvc.perform(withCsrf(as(admin, post(USERS_URL + "/" + id + "/" + action))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    // ===== 전이 =====

    @ParameterizedTest(name = "{1} → {0} → {2}")
    @CsvSource({
            "approve,  PENDING,   ACTIVE",
            "withdraw, PENDING,   WITHDRAWN",
            "withdraw, ACTIVE,    WITHDRAWN",
            "restore,  WITHDRAWN, ACTIVE"})
    void 허용되는_전이는_200_과_바뀐_회원을_준다(String action, UserStatus from, UserStatus to) throws Exception {
        User target = saveMember("au_target", from);
        User bystander = saveMember("au_bystander", from);

        String body = mockMvc.perform(withCsrf(as(admin, post(url(target, action)))))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.keys()", containsInAnyOrder("id", "username", "nickname", "name", "status",
                        "role", "provider", "createdAt", "lastLoginAt", "self")))
                .andExpect(jsonPath("$.id").value(target.getId()))
                .andExpect(jsonPath("$.username").value("au_target"))
                .andExpect(jsonPath("$.status").value(to.name()))
                .andExpect(jsonPath("$.createdAt").value("2026-02-01T09:00:00+09:00"))
                .andExpect(jsonPath("$.self").value(false))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(STORED_PASSWORD);
        assertThat(storedStatus(target)).isEqualTo(to);
        assertThat(storedStatus(bystander)).as("다른 회원은 그대로다").isEqualTo(from);
    }

    @ParameterizedTest(name = "{1} → {0}")
    @CsvSource({
            "approve,  ACTIVE",
            "approve,  WITHDRAWN",
            "withdraw, WITHDRAWN",
            "restore,  PENDING",
            "restore,  ACTIVE"})
    void 허용되지_않는_전이는_409_이고_상태와_토큰이_그대로다(String action, UserStatus from) throws Exception {
        User target = saveMember("au_target", from);
        tokenService.issueTokenPair(target);

        mockMvc.perform(withCsrf(as(admin, post(url(target, action)))))
                .andExpect(status().isConflict())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
        assertThat(storedStatus(target)).isEqualTo(from);
        assertThat(refreshTokenRepository.findAll()).hasSize(1).noneMatch(RefreshToken::isRevoked);
    }

    // ===== 탈퇴 =====

    @Test
    void 본인은_탈퇴시킬_수_없고_상태와_토큰이_그대로다() throws Exception {
        tokenService.issueTokenPair(admin);

        mockMvc.perform(withCsrf(as(admin, post(url(admin, "withdraw")))))
                .andExpect(status().isConflict())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("CANNOT_WITHDRAW_SELF"));
        assertThat(storedStatus(admin)).isEqualTo(UserStatus.ACTIVE);
        assertThat(refreshTokenRepository.findAll()).hasSize(1).noneMatch(RefreshToken::isRevoked);
    }

    @Test
    void 탈퇴시키면_그_회원의_모든_로그인이_재발급되지_않고_다른_회원은_그대로다() throws Exception {
        User target = saveMember("au_target", UserStatus.ACTIVE);
        User bystander = saveMember("au_bystander", UserStatus.ACTIVE);
        TokenPair phone = tokenService.issueTokenPair(target);
        TokenPair laptop = tokenService.issueTokenPair(target);
        TokenPair others = tokenService.issueTokenPair(bystander);

        mockMvc.perform(withCsrf(as(admin, post(url(target, "withdraw"))))).andExpect(status().isOk());

        assertThat(refreshTokenRepository.findAll().stream().filter(t -> t.getUserId().equals(target.getId())))
                .hasSize(2).allMatch(RefreshToken::isRevoked);
        for (TokenPair tokens : new TokenPair[]{phone, laptop}) {
            mockMvc.perform(withCsrf(refresh(tokens)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("REFRESH_INVALID"));
        }
        mockMvc.perform(withCsrf(refresh(others))).andExpect(status().isNoContent());
    }

    /** 복구는 상태만 되돌린다. 탈퇴할 때 폐기한 토큰이 되살아나면 안 된다. */
    @Test
    void 복구해도_탈퇴_때_폐기한_토큰은_되살아나지_않는다() throws Exception {
        User target = saveMember("au_target", UserStatus.ACTIVE);
        TokenPair tokens = tokenService.issueTokenPair(target);
        mockMvc.perform(withCsrf(as(admin, post(url(target, "withdraw"))))).andExpect(status().isOk());

        mockMvc.perform(withCsrf(as(admin, post(url(target, "restore"))))).andExpect(status().isOk());

        assertThat(storedStatus(target)).isEqualTo(UserStatus.ACTIVE);
        mockMvc.perform(withCsrf(refresh(tokens))).andExpect(status().isUnauthorized());
    }

    @Test
    void 토큰_폐기가_실패하면_상태도_바뀌지_않고_500() throws Exception {
        User target = saveMember("au_target", UserStatus.ACTIVE);
        willThrow(new IllegalStateException("폐기 실패")).given(tokenService).revokeAllForUser(target.getId());

        mockMvc.perform(withCsrf(as(admin, post(url(target, "withdraw")))))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
        assertThat(storedStatus(target)).isEqualTo(UserStatus.ACTIVE);
    }

    private static UserStatus startStatusOf(String action) {
        return switch (action) {
            case "approve" -> UserStatus.PENDING;
            case "withdraw" -> UserStatus.ACTIVE;
            case "restore" -> UserStatus.WITHDRAWN;
            default -> throw new IllegalArgumentException(action);
        };
    }

    private static String url(User target, String action) {
        return USERS_URL + "/" + target.getId() + "/" + action;
    }

    private static MockHttpServletRequestBuilder refresh(TokenPair tokens) {
        return post("/api/auth/refresh").cookie(new Cookie(CookieUtil.REFRESH_TOKEN, tokens.refreshToken()));
    }
}
