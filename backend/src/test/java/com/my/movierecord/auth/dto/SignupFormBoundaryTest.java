package com.my.movierecord.auth.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 회원가입 규칙의 경계값. SPA 회원가입 화면이 즉시 피드백용으로 같은 규칙을 손으로 옮겨 두었으므로(frontend 의
 * {@code src/pages/auth/signupRules.test.ts}), 같은 표를 양쪽에 두어 한쪽만 바뀌면 테스트가 깨지게 한다.
 * 한쪽을 바꾸면 다른 쪽도 바꾼다.
 */
class SignupFormBoundaryTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    static Stream<Arguments> usernames() {
        return Stream.of(
                Arguments.of("ab", "아이디는 3~20자 사이여야 합니다."),
                Arguments.of("abc", null),
                Arguments.of("a".repeat(20), null),
                Arguments.of("a".repeat(21), "아이디는 3~20자 사이여야 합니다."),
                Arguments.of("google_abc", "사용할 수 없는 아이디 형식입니다."),
                Arguments.of("naver_abc", "사용할 수 없는 아이디 형식입니다."),
                // 대소문자를 구분하지 않는다(아이디 조회·유니크 제약과 같음).
                Arguments.of("Google_abc", "사용할 수 없는 아이디 형식입니다."),
                Arguments.of("NAVER_abc", "사용할 수 없는 아이디 형식입니다."),
                Arguments.of("mygoogle_abc", null),
                Arguments.of("google", null),
                Arguments.of("   ", "아이디를 입력해주세요."),
                // Java 의 `.` 은 줄 끝 문자와 맞지 않는다.
                Arguments.of("ab\ncd", "사용할 수 없는 아이디 형식입니다."),
                Arguments.of("abc\u2028", "사용할 수 없는 아이디 형식입니다."),
                // String.trim 은 NBSP 를 지우지 않으므로 빈 값이 아니다(길이 3).
                Arguments.of("\u00a0\u00a0\u00a0", null));
    }

    static Stream<Arguments> passwords() {
        return Stream.of(
                Arguments.of("a".repeat(7), "비밀번호는 8~72자 사이여야 합니다."),
                Arguments.of("a".repeat(8), null),
                Arguments.of("a".repeat(72), null),
                Arguments.of("a".repeat(73), "비밀번호는 8~72자 사이여야 합니다."),
                Arguments.of("가".repeat(24), null),
                Arguments.of("가".repeat(25), "비밀번호가 너무 깁니다. 한글은 한 글자가 3바이트로 계산되어 72바이트 이내여야 합니다."),
                Arguments.of("a".repeat(71) + "é", "비밀번호가 너무 깁니다. 한글은 한 글자가 3바이트로 계산되어 72바이트 이내여야 합니다."),
                Arguments.of("        ", "비밀번호를 입력해주세요."));
    }

    /** 만 14세 이상 확인. 빠지거나 false 면 가입할 수 없다. */
    static Stream<Arguments> ageConfirmations() {
        return Stream.of(
                Arguments.of(Boolean.TRUE, null),
                Arguments.of(Boolean.FALSE, "만 14세 이상만 가입할 수 있습니다."),
                Arguments.of(null, "만 14세 이상만 가입할 수 있습니다."));
    }

    @ParameterizedTest(name = "아이디 \"{0}\" → {1}")
    @MethodSource("usernames")
    void 아이디_경계값(String username, String expected) {
        SignupForm form = valid();
        form.setUsername(username);
        assertMessage(form, "username", expected);
    }

    @ParameterizedTest(name = "비밀번호 \"{0}\" → {1}")
    @MethodSource("passwords")
    void 비밀번호_경계값(String password, String expected) {
        SignupForm form = valid();
        form.setPassword(password);
        form.setPasswordConfirm(password);
        assertMessage(form, "password", expected);
    }

    @ParameterizedTest(name = "만 14세 확인 {0} → {1}")
    @MethodSource("ageConfirmations")
    void 만_14세_확인(Boolean ageConfirmed, String expected) {
        SignupForm form = valid();
        form.setAgeConfirmed(ageConfirmed);
        assertMessage(form, "ageConfirmed", expected);
    }

    /** 기대 문구가 없으면 그 필드에 위반이 없어야 하고, 있으면 그 문구가 위반 중에 있어야 한다(서버는 여러 개를 줄 수 있다). */
    private static void assertMessage(SignupForm form, String field, String expected) {
        List<String> messages = validator.validate(form).stream()
                .filter(v -> v.getPropertyPath().toString().equals(field))
                .map(ConstraintViolation::getMessage)
                .toList();
        if (expected == null) {
            assertThat(messages).isEmpty();
        } else {
            assertThat(messages).contains(expected);
        }
    }

    private static SignupForm valid() {
        SignupForm form = new SignupForm();
        form.setUsername("newuser");
        form.setPassword("pass1234");
        form.setPasswordConfirm("pass1234");
        form.setAgeConfirmed(true);
        return form;
    }
}
