package com.my.movierecord.auth.dto;

import com.my.movierecord.common.validation.Utf8MaxBytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class SignupForm {

    @NotBlank(message = "이름을 입력해주세요.")
    @Size(max = 50, message = "이름은 50자 이내여야 합니다.")
    private String name;

    @NotBlank(message = "아이디를 입력해주세요.")
    @Size(min = 3, max = 20, message = "아이디는 3~20자 사이여야 합니다.")
    @Pattern(regexp = "^(?!(google|naver)_).*", message = "사용할 수 없는 아이디 형식입니다.")
    private String username;

    @NotBlank(message = "비밀번호를 입력해주세요.")
    @Size(min = 8, max = 72, message = "비밀번호는 8~72자 사이여야 합니다.")
    // BCrypt 상한. 한글 등 여러 바이트 글자는 72자보다 먼저 걸린다(예: 한글 24자).
    @Utf8MaxBytes(value = 72, message = "비밀번호가 너무 깁니다. 한글은 한 글자가 3바이트로 계산되어 72바이트 이내여야 합니다.")
    private String password;

    @NotBlank(message = "비밀번호 확인을 입력해주세요.")
    private String passwordConfirm;

    /** 비밀번호 확인이 비밀번호와 다른지. 둘 중 하나라도 비어 있으면 필드 검증이 먼저 잡으므로 false. */
    public boolean isPasswordMismatch() {
        return password != null && passwordConfirm != null && !password.equals(passwordConfirm);
    }
}
