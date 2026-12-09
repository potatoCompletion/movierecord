package com.my.movierecord.common.api;

import java.util.List;

/** 컨트롤러가 직접 검사한 요청 본문 오류. 400 {@code VALIDATION_FAILED}로 응답한다. */
public class FieldValidationException extends RuntimeException {

    private final transient List<ApiProblems.FieldViolation> errors;

    public FieldValidationException(List<ApiProblems.FieldViolation> errors) {
        super("request body validation failed: " + errors.stream().map(ApiProblems.FieldViolation::field).toList());
        this.errors = List.copyOf(errors);
    }

    public List<ApiProblems.FieldViolation> getErrors() {
        return errors;
    }
}
