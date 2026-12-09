package com.my.movierecord.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 문자열의 UTF-8 바이트 길이 상한. {@code null}은 통과한다(필수 여부는 {@code @NotBlank} 등이 맡는다).
 *
 * <p>BCrypt 는 비밀번호를 72바이트까지만 쓰고, 더 긴 값을 해시하려 하면 예외를 던진다. 글자 수 제한({@code @Size})만으로는
 * 한글처럼 여러 바이트인 글자를 막지 못하므로 비밀번호에 함께 단다.
 */
@Documented
@Constraint(validatedBy = Utf8MaxBytesValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface Utf8MaxBytes {

    int value();

    String message() default "값이 너무 깁니다.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
