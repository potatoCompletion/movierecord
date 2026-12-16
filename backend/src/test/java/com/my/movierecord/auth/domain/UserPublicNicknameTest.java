package com.my.movierecord.auth.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** 다른 사람에게 보이는 작성자 이름({@link User#getPublicNickname()}) 규칙. */
class UserPublicNicknameTest {

    private static final String USERNAME = "reel.keeper";

    @Test
    void 닉네임이_없으면_기본_이름으로_보인다() {
        assertThat(user(USERNAME, null).getPublicNickname()).isEqualTo("관객");
    }

    @ParameterizedTest
    @ValueSource(strings = {"reel.keeper", "Reel.Keeper", "reel.keeper_1234", "REEL.KEEPER_0000"})
    void 아이디에서_만든_닉네임은_기본_이름으로_보인다(String nickname) {
        assertThat(user(USERNAME, nickname).getPublicNickname()).isEqualTo("관객");
    }

    @ParameterizedTest
    @ValueSource(strings = {"영화광", "관객_48213", "reel.keeper_123", "reel.keeper_12345", "reel.keeper_12a4",
            "reel.keeper1234", "reel.keeper_", "reel.keeper_1234_", "reel.keepers", "my_reel.keeper", "reelxkeeper_1234"})
    void 직접_정한_닉네임과_자동_닉네임은_그대로_보인다(String nickname) {
        assertThat(user(USERNAME, nickname).getPublicNickname()).isEqualTo(nickname);
    }

    @ParameterizedTest
    @CsvSource({"google_g001,google_g001", "naver_n-01,naver_n-01"})
    void 소셜_가입의_예전_기본_닉네임도_기본_이름으로_보인다(String username, String nickname) {
        assertThat(user(username, nickname).getPublicNickname()).isEqualTo("관객");
    }

    @Test
    void 본인과_관리자용_이름은_바뀌지_않는다() {
        assertThat(user(USERNAME, null).getDisplayNickname()).isEqualTo(USERNAME);
        assertThat(user(USERNAME, USERNAME).getDisplayNickname()).isEqualTo(USERNAME);
        assertThat(user(USERNAME, "영화광").getDisplayNickname()).isEqualTo("영화광");
    }

    private static User user(String username, String nickname) {
        return User.builder().username(username).password("x").name("이름").nickname(nickname).build();
    }
}
