package com.my.movierecord.auth.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

/** 소셜 첫 가입의 만 14세 확인. 규칙과 문구는 일반 가입({@link SignupForm#getAgeConfirmed()})과 같다. 값은 저장하지 않는다. */
@Getter
@Setter
public class SocialSignupForm {

    @NotNull(message = SignupForm.AGE_CONFIRMATION_MESSAGE)
    @AssertTrue(message = SignupForm.AGE_CONFIRMATION_MESSAGE)
    private Boolean ageConfirmed;
}
