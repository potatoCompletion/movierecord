package com.my.movierecord.auth.dto;

import com.my.movierecord.common.validation.Utf8MaxBytes;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * 회원가입 입력. 실명은 받지 않는다(닉네임은 가입할 때 자동으로 정한다, {@code NewUserSaver}).
 */
@Getter
@Setter
public class SignupForm {

    /** 만 14세 미만은 가입할 수 없다. 화면의 체크박스만 믿지 않고 서버가 다시 본다. 값은 저장하지 않는다. */
    public static final String AGE_CONFIRMATION_MESSAGE = "만 14세 이상만 가입할 수 있습니다.";

    @NotBlank(message = "아이디를 입력해주세요.")
    @Size(min = 3, max = 20, message = "아이디는 3~20자 사이여야 합니다.")
    // 소셜 계정 아이디(google_·naver_ 접두사)와 겹치지 않게 한다. 아이디 조회·유니크 제약이 대소문자를 구분하지 않으므로
    // (V1__init.sql 의 utf8mb4_unicode_ci) 접두사도 대소문자 없이 막는다.
    @Pattern(regexp = "^(?!(?i:google|naver)_).*", message = "사용할 수 없는 아이디 형식입니다.")
    private String username;

    @NotBlank(message = "비밀번호를 입력해주세요.")
    @Size(min = 8, max = 72, message = "비밀번호는 8~72자 사이여야 합니다.")
    // BCrypt 상한. 한글 등 여러 바이트 글자는 72자보다 먼저 걸린다(예: 한글 24자).
    @Utf8MaxBytes(value = 72, message = "비밀번호가 너무 깁니다. 한글은 한 글자가 3바이트로 계산되어 72바이트 이내여야 합니다.")
    private String password;

    @NotBlank(message = "비밀번호 확인을 입력해주세요.")
    private String passwordConfirm;

    @NotNull(message = AGE_CONFIRMATION_MESSAGE)
    @AssertTrue(message = AGE_CONFIRMATION_MESSAGE)
    private Boolean ageConfirmed;

    /** 비밀번호 확인이 비밀번호와 다른지. 둘 중 하나라도 비어 있으면 필드 검증이 먼저 잡으므로 false. */
    public boolean isPasswordMismatch() {
        return password != null && passwordConfirm != null && !password.equals(passwordConfirm);
    }
}
