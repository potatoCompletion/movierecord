package com.my.movierecord.record.dto;

import com.my.movierecord.record.enums.Emotion;
import com.my.movierecord.support.WatchRecordFixture;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** {@link RecordForm} 규칙. 서버 렌더링 폼과 {@code /api/records} 가 같은 규칙을 쓴다. */
class RecordFormRulesTest {

    private static final String RANGE_MIN = "별점은 0.5점 이상이어야 합니다.";
    private static final String RANGE_MAX = "별점은 5점 이하여야 합니다.";
    private static final String STEP = "별점은 0.5점 단위로 선택해주세요.";

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();

    @AfterAll
    static void close() {
        FACTORY.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.5", "1", "1.0", "2.5", "4.50", "5.0", "5"})
    void 별점_0점5_단위는_통과(String rating) {
        assertThat(ratingMessages(rating)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"0.0," + RANGE_MIN, "0.7," + STEP, "4.25," + STEP, "4.9," + STEP, "5.5," + RANGE_MAX, "-1," + RANGE_MIN})
    void 별점이_범위나_단위를_벗어나면_오류(String rating, String message) {
        assertThat(ratingMessages(rating)).containsExactly(message);
    }

    /** 지수가 아주 큰 값도 자릿수를 펼치지 않고 바로 거절한다. */
    @ParameterizedTest
    @ValueSource(strings = {"1e2000000000", "1e-2000000000"})
    void 별점_지수가_아주_커도_바로_거절(String rating) {
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> assertThat(ratingMessages(rating)).isNotEmpty());
    }

    @Test
    void 감정에_빈_원소가_있으면_오류() {
        RecordForm form = WatchRecordFixture.validForm();
        form.setEmotions(new HashSet<>(java.util.Arrays.asList(Emotion.FUNNY, null)));

        assertThat(VALIDATOR.validate(form)).singleElement()
                .satisfies(v -> assertThat(v.getPropertyPath()).hasToString("emotions"));
    }

    @ParameterizedTest
    @CsvSource({"1000-01-01,true", "9999-12-31,true", "0999-12-31,false", "+10000-01-01,false"})
    void 감상일은_DB가_저장할_수_있는_날짜만(String date, boolean valid) {
        RecordForm form = WatchRecordFixture.validForm();
        form.setWatchedDate(LocalDate.parse(date));

        assertThat(VALIDATOR.validate(form).isEmpty()).isEqualTo(valid);
    }

    private static List<String> ratingMessages(String rating) {
        RecordForm form = WatchRecordFixture.validForm();
        form.setRating(new BigDecimal(rating));
        Set<ConstraintViolation<RecordForm>> violations = VALIDATOR.validate(form);
        assertThat(violations).allSatisfy(v -> assertThat(v.getPropertyPath()).hasToString("rating"));
        return violations.stream().map(ConstraintViolation::getMessage).toList();
    }
}
