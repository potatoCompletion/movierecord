package com.my.movierecord.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.math.BigDecimal;

public class HalfStepValidator implements ConstraintValidator<HalfStep, BigDecimal> {

    private static final BigDecimal STEPS_PER_UNIT = BigDecimal.valueOf(2);

    /**
     * 2배가 정수인지로 본다. 나머지 연산({@code remainder})은 {@code 1e2000000000}처럼 지수가 큰 입력의 자릿수를 모두 펼쳐
     * 오래 걸리므로 쓰지 않는다.
     */
    @Override
    public boolean isValid(BigDecimal value, ConstraintValidatorContext context) {
        return value == null || value.multiply(STEPS_PER_UNIT).stripTrailingZeros().scale() <= 0;
    }
}
