package com.my.movierecord.mypage.api;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.security.CookieUtil;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.BDDMockito.willReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code PATCH /api/me/nickname}, {@code GET /api/me/nickname-availability}. 저장 결과는 DB 에서 다시 읽어 확인한다. */
class MyPageNicknameApiTest extends MyPageApiTestSupport {

    private static final String URL = "/api/me/nickname";
    private static final String AVAILABILITY_URL = "/api/me/nickname-availability";

    private static final String SIZE_MESSAGE = "닉네임은 2자 이상 50자 이하로 입력해주세요.";
    private static final String PATTERN_MESSAGE = "닉네임은 한글, 영문, 숫자, 밑줄(_)만 사용할 수 있습니다.";
    private static final String BLANK_MESSAGE = "닉네임을 입력해주세요.";

    // ===== 변경 =====

    @Test
    void 바꾸면_200과_새_값을_주고_토큰은_다시_발급하지_않는다() throws Exception {
        MvcResult result = mockMvc.perform(withCsrf(as(me, nicknamePatch("새이름_01"))))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.id").value(me.getId()))
                .andExpect(jsonPath("$.username").value("mp_me"))
                .andExpect(jsonPath("$.nickname").value("새이름_01"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andReturn();

        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .noneMatch(cookie -> cookie.startsWith(CookieUtil.ACCESS_TOKEN + "=")
                        || cookie.startsWith(CookieUtil.REFRESH_TOKEN + "="));
        assertThat(storedNickname(me)).isEqualTo("새이름_01");
        assertThat(storedNickname(other)).isEqualTo("이미있음");
    }

    /** 토큰의 닉네임 클레임은 옛 값이지만 {@code GET /api/me}는 DB 값을 준다. */
    @Test
    void 바꾼_직후_같은_토큰의_현재_사용자_조회가_새_값을_준다() throws Exception {
        mockMvc.perform(withCsrf(as(me, nicknamePatch("새이름")))).andExpect(status().isOk());

        mockMvc.perform(as(me, get("/api/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("새이름"));
    }

    @ParameterizedTest(name = "{0}자")
    @ValueSource(ints = {2, 50})
    void 길이_경계_안은_저장한다(int length) throws Exception {
        String nickname = "가".repeat(length);

        mockMvc.perform(withCsrf(as(me, nicknamePatch(nickname))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value(nickname));
        assertThat(storedNickname(me)).isEqualTo(nickname);
    }

    static Stream<Arguments> invalidBodies() {
        return Stream.of(
                arguments("1자", body("가"), "Size", SIZE_MESSAGE),
                arguments("51자", body("가".repeat(51)), "Size", SIZE_MESSAGE),
                arguments("공백 포함", body("영화 광"), "Pattern", PATTERN_MESSAGE),
                arguments("하이픈", body("movie-fan"), "Pattern", PATTERN_MESSAGE),
                arguments("자모", body("ㅋㅋㅋ"), "Pattern", PATTERN_MESSAGE),
                arguments("빈 값", body(""), "NotBlank", BLANK_MESSAGE),
                arguments("공백뿐", body("   "), "NotBlank", BLANK_MESSAGE),
                arguments("null", "{\"nickname\":null}", "NotBlank", BLANK_MESSAGE),
                arguments("필드 없음", "{}", "NotBlank", BLANK_MESSAGE));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidBodies")
    void 규칙에_어긋나면_400이고_폼과_같은_문구를_준다(String label, String body, String code, String message)
            throws Exception {
        mockMvc.perform(withCsrf(as(me, jsonPatch(body))))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("nickname")))
                .andExpect(jsonPath("$.errors[?(@.code == '" + code + "')].message", contains(message)));
        assertThat(storedNickname(me)).isEqualTo("영화광");
    }

    @Test
    void 이미_쓰는_닉네임은_409() throws Exception {
        mockMvc.perform(withCsrf(as(me, nicknamePatch("이미있음"))))
                .andExpect(status().isConflict())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("NICKNAME_TAKEN"))
                .andExpect(jsonPath("$.detail").value("이미 사용 중인 닉네임입니다."));
        assertThat(storedNickname(me)).isEqualTo("영화광");
    }

    /** 다른 요청이 확인 직후 같은 닉네임을 저장한 상황: 사전 검사는 "없음"을 보고, 커밋할 때 실제 UNIQUE 제약을 어긴다. */
    @Test
    void 사전_검사를_통과한_뒤_UNIQUE_제약을_어겨도_409() throws Exception {
        willReturn(false).given(userRepository).existsByNicknameAndIdNot("이미있음", me.getId());

        mockMvc.perform(withCsrf(as(me, nicknamePatch("이미있음"))))
                .andExpect(status().isConflict())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("NICKNAME_TAKEN"));
        assertThat(storedNickname(me)).isEqualTo("영화광");
    }

    @Test
    void 지금_내_닉네임으로_저장하는_것은_200() throws Exception {
        mockMvc.perform(withCsrf(as(me, nicknamePatch("영화광"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("영화광"));
    }

    @Test
    void 요청_본문의_사용자_관련_값은_쓰지_않는다() throws Exception {
        String body = "{\"id\":" + other.getId() + ",\"userId\":" + other.getId()
                + ",\"username\":\"mp_other\",\"nickname\":\"새이름\"}";

        mockMvc.perform(withCsrf(as(me, jsonPatch(body))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(me.getId()));
        assertThat(storedNickname(me)).isEqualTo("새이름");
        assertThat(storedNickname(other)).isEqualTo("이미있음");
    }

    @Test
    void 비로그인_변경은_401() throws Exception {
        mockMvc.perform(withCsrf(nicknamePatch("새이름")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void 탈퇴한_사용자의_남은_토큰으로는_바꿀_수_없다() throws Exception {
        User withdrawn = saveUser("mp_gone", "떠난이", UserStatus.WITHDRAWN);

        mockMvc.perform(withCsrf(as(withdrawn, nicknamePatch("새이름"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        assertThat(storedNickname(withdrawn)).isEqualTo("떠난이");
    }

    @Test
    void CSRF_토큰이_없으면_403() throws Exception {
        mockMvc.perform(as(me, nicknamePatch("새이름")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        assertThat(storedNickname(me)).isEqualTo("영화광");
    }

    // ===== 사용 가능 여부 =====

    static Stream<Arguments> availabilityCases() {
        return Stream.of(
                arguments("새이름", true, "OK", "사용 가능한 닉네임입니다."),
                arguments("가나", true, "OK", "사용 가능한 닉네임입니다."),
                arguments("가".repeat(50), true, "OK", "사용 가능한 닉네임입니다."),
                // 지금 내 닉네임
                arguments("영화광", true, "OK", "사용 가능한 닉네임입니다."),
                arguments("이미있음", false, "TAKEN", "이미 사용 중인 닉네임입니다."),
                arguments("가", false, "INVALID_FORMAT", "유효하지 않은 닉네임 형식입니다."),
                arguments("가".repeat(51), false, "INVALID_FORMAT", "유효하지 않은 닉네임 형식입니다."),
                arguments("영화 광", false, "INVALID_FORMAT", "유효하지 않은 닉네임 형식입니다."),
                arguments("", false, "INVALID_FORMAT", "유효하지 않은 닉네임 형식입니다."),
                arguments("   ", false, "INVALID_FORMAT", "유효하지 않은 닉네임 형식입니다."));
    }

    /** 서버 렌더링 화면의 확인({@code /my-page/check-nickname})과 판정·문구가 같은지도 함께 본다. */
    @ParameterizedTest(name = "\"{0}\" → {2}")
    @MethodSource("availabilityCases")
    void 사용_가능_여부는_항상_200이고_서버_렌더링_확인과_같다(String nickname, boolean available, String reason,
                                                String message) throws Exception {
        mockMvc.perform(as(me, get(AVAILABILITY_URL).param("nickname", nickname)))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.available").value(available))
                .andExpect(jsonPath("$.reason").value(reason))
                .andExpect(jsonPath("$.message").value(message));

        mockMvc.perform(as(me, get("/my-page/check-nickname").param("nickname", nickname)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(available))
                .andExpect(jsonPath("$.message").value(message));
    }

    @Test
    void 닉네임_파라미터가_없으면_400() throws Exception {
        mockMvc.perform(as(me, get(AVAILABILITY_URL)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void 비로그인_확인은_401() throws Exception {
        mockMvc.perform(get(AVAILABILITY_URL).param("nickname", "새이름"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    private String storedNickname(User user) {
        return userRepository.findById(user.getId()).orElseThrow().getNickname();
    }

    private static MockHttpServletRequestBuilder nicknamePatch(String nickname) {
        return jsonPatch(body(nickname));
    }

    private static MockHttpServletRequestBuilder jsonPatch(String body) {
        return patch(URL).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static String body(String nickname) {
        return "{\"nickname\":\"" + nickname + "\"}";
    }
}
