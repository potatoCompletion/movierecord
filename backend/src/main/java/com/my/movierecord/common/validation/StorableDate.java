package com.my.movierecord.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * MySQL {@code DATE} 범위(1000-01-01 ~ 9999-12-31) 안의 날짜. {@code null}은 통과한다.
 *
 * <p>{@code LocalDate}는 다섯 자리 연도도 읽으므로, 이 검사가 없으면 그런 값이 저장 단계의 DB 오류(500)가 된다.
 */
@Documented
@Constraint(validatedBy = StorableDateValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface StorableDate {

    String message() default "날짜가 올바르지 않습니다.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
