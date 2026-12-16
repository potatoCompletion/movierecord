package com.my.movierecord.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.time.LocalDate;

public class StorableDateValidator implements ConstraintValidator<StorableDate, LocalDate> {

    private static final int MIN_YEAR = 1000;
    private static final int MAX_YEAR = 9999;

    @Override
    public boolean isValid(LocalDate value, ConstraintValidatorContext context) {
        return value == null || (value.getYear() >= MIN_YEAR && value.getYear() <= MAX_YEAR);
    }
}
