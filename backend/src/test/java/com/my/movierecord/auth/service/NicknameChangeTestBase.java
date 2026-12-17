package com.my.movierecord.auth.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.exception.NicknameAlreadyExistsException;
import com.my.movierecord.auth.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.BDDMockito.willThrow;

/**
 * 닉네임 변경({@link NicknameChangeService})의 중복 판정을 실제 스키마로 본다. H2(MODE=MySQL)와 MySQL(Testcontainers) 하위
 * 클래스가 같은 검사를 돌린다. 제약 위반 메시지의 형식과 문자열 비교 규칙이 DB 마다 다르기 때문이다.
 *
 * <p>제약 위반은 커밋할 때 나므로 하위 클래스는 테스트 트랜잭션을 쓰지 않고, 만든 행은 여기서 직접 지운다.
 */
abstract class NicknameChangeTestBase {

    @Autowired
    NicknameChangeService nicknameChangeService;

    @MockitoSpyBean
    UserRepository userRepository;

    User me;
    User other;

    @BeforeEach
    void setUp() {
        me = saveUser("nc_me", "nc_mine");
        other = saveUser("nc_other", "nc_taken");
    }

    @AfterEach
    void tearDown() {
        userRepository.deleteAll(userRepository.findAll().stream()
                .filter(user -> user.getUsername().startsWith("nc_"))
                .toList());
    }

    @Test
    void 쓰지_않는_닉네임으로_바꾼다() {
        nicknameChangeService.change(me.getId(), "nc_new");

        assertThat(storedNickname(me)).isEqualTo("nc_new");
    }

    @Test
    void 내_닉네임의_대소문자만_바꿀_수_있다() {
        nicknameChangeService.change(me.getId(), "NC_Mine");

        assertThat(storedNickname(me)).isEqualTo("NC_Mine");
    }

    @Test
    void 사전_검사에서_걸리면_중복_예외다() {
        assertThatThrownBy(() -> nicknameChangeService.change(me.getId(), "nc_taken"))
                .isInstanceOf(NicknameAlreadyExistsException.class);
        assertThat(storedNickname(me)).isEqualTo("nc_mine");
    }

    /** 다른 요청이 확인 직후 같은 닉네임을 저장한 상황: 조회는 "없음"을 보고, 커밋할 때 {@code uk_users_nickname}을 어긴다. */
    @Test
    void 커밋할_때_닉네임_UNIQUE_제약을_어겨도_중복_예외다() {
        willReturn(false).given(userRepository).existsByNicknameAndIdNot("nc_taken", me.getId());

        assertThatThrownBy(() -> nicknameChangeService.change(me.getId(), "nc_taken"))
                .isInstanceOf(NicknameAlreadyExistsException.class)
                .hasCauseInstanceOf(DataIntegrityViolationException.class);
        assertThat(storedNickname(me)).isEqualTo("nc_mine");
    }

    @Test
    void 닉네임과_무관한_무결성_오류는_그대로_던진다() {
        DataIntegrityViolationException unrelated =
                new DataIntegrityViolationException("Duplicate entry for key 'users.uk_users_username'");
        willThrow(unrelated).given(userRepository).findById(me.getId());

        assertThatThrownBy(() -> nicknameChangeService.change(me.getId(), "nc_new")).isSameAs(unrelated);
    }

    private String storedNickname(User user) {
        return userRepository.findByUsername(user.getUsername()).orElseThrow().getNickname();
    }

    private User saveUser(String username, String nickname) {
        return userRepository.saveAndFlush(User.builder()
                .username(username)
                .password("{noop}x")
                .name("이름")
                .nickname(nickname)
                .status(UserStatus.ACTIVE)
                .build());
    }
}
