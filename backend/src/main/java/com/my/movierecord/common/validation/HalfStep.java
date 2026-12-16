package com.my.movierecord.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 0.5 의 배수(0, 0.5, 1.0, ...). {@code null}은 통과한다. 범위는 {@code @DecimalMin}·{@code @DecimalMax}가 맡는다. */
@Documented
@Constraint(validatedBy = HalfStepValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface HalfStep {

    String message() default "0.5 단위여야 합니다.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
