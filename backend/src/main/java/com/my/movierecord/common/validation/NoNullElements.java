package com.my.movierecord.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 컬렉션에 {@code null} 원소가 없어야 한다. {@code null} 컬렉션은 통과한다(필수 여부는 {@code @NotEmpty} 등이 맡는다).
 *
 * <p>원소에 {@code @NotNull}을 달면 오류 경로가 필드 이름이 아니라 원소 경로가 되므로, 필드 이름으로 알려야 할 때 쓴다.
 */
@Documented
@Constraint(validatedBy = NoNullElementsValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface NoNullElements {

    String message() default "빈 값이 들어 있습니다.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
