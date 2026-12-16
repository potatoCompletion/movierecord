package com.my.movierecord.record.dto;

import com.my.movierecord.common.validation.HalfStep;
import com.my.movierecord.common.validation.NoNullElements;
import com.my.movierecord.common.validation.StorableDate;
import com.my.movierecord.movie.domain.ContentMediaTypes;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.enums.Emotion;
import com.my.movierecord.record.enums.Immersion;
import com.my.movierecord.record.enums.Story;
import com.my.movierecord.record.enums.Taste;
import com.my.movierecord.record.service.WatchRecordSaveCommand;
import com.my.movierecord.tmdb.image.TmdbImagePath;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

@Getter
@Setter
public class RecordForm {

    /** {@link #isContentSelectionValid()} 오류의 필드 이름. 입력 필드가 아니므로 API 는 요청 필드 이름으로 바꿔 알린다. */
    public static final String CONTENT_SELECTION_FIELD = "contentSelectionValid";

    @NotBlank(message = "제목은 필수입니다.")
    @Size(max = 200, message = "제목은 200자 이하로 입력해주세요.")
    private String title;

    @NotNull(message = "감상일은 필수입니다.")
    @StorableDate(message = "감상일이 올바르지 않습니다.")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate watchedDate;

    // 작품을 고르면 둘 다 채워진다. 검사는 isContentSelectionValid() 에서 함께 한다.
    private Long tmdbId;
    private String mediaType;
    // 빈 값은 '포스터 없음'(작품을 고르지 않고 제목만 입력한 경우)이므로 허용한다.
    @Size(max = TmdbImagePath.MAX_LENGTH, message = "포스터 정보가 올바르지 않습니다.")
    @Pattern(regexp = "(" + TmdbImagePath.REGEX + ")?", message = "포스터 정보가 올바르지 않습니다.")
    private String posterPath;

    @Size(max = 1000, message = "한줄평은 1000자 이하로 입력해주세요.")
    private String oneLiner;

    @NotNull(message = "몰입감을 선택해주세요.")
    private Immersion immersion;

    @NotNull(message = "스토리를 선택해주세요.")
    private Story story;

    @NotEmpty(message = "감정을 1개 이상 선택해주세요.")
    @NoNullElements(message = "감정 선택이 올바르지 않습니다.")
    private Set<Emotion> emotions = new HashSet<>();

    @Size(max = 1000, message = "좋았던 점은 1000자 이하로 입력해주세요.")
    private String goodPoints;

    @Size(max = 1000, message = "아쉬웠던 점은 1000자 이하로 입력해주세요.")
    private String badPoints;

    @NotNull(message = "내 취향 여부를 선택해주세요.")
    private Taste taste;

    @NotNull(message = "별점을 선택해주세요.")
    @DecimalMin(value = "0.5", message = "별점은 0.5점 이상이어야 합니다.")
    @DecimalMax(value = "5.0", message = "별점은 5점 이하여야 합니다.")
    @HalfStep(message = "별점은 0.5점 단위로 선택해주세요.")
    private BigDecimal rating;

    /**
     * 작품 선택 정보 검사. mediaType 은 비어 있거나 {@link ContentMediaTypes} 의 값(movie, tv)이어야 하고,
     * 작품을 골랐으면(tmdbId 있음) 반드시 그 값 중 하나여야 한다. 대소문자도 구분한다.
     */
    @AssertTrue(message = "작품 정보가 올바르지 않습니다. 작품을 다시 선택해주세요.")
    public boolean isContentSelectionValid() {
        boolean mediaTypeEmpty = mediaType == null || mediaType.isEmpty();
        if (tmdbId == null && mediaTypeEmpty) {
            return true;
        }
        return ContentMediaTypes.isValid(mediaType);
    }

    public static RecordForm fromEntity(WatchRecord wr) {
        RecordForm form = new RecordForm();
        form.title = wr.getTitle();
        form.watchedDate = wr.getWatchedDate();
        form.oneLiner = wr.getOneLiner();
        form.immersion = wr.getImmersion();
        form.story = wr.getStory();
        form.emotions = new HashSet<>(wr.getEmotions());
        form.goodPoints = wr.getGoodPoints();
        form.badPoints = wr.getBadPoints();
        form.taste = wr.getTaste();
        form.rating = wr.getRating();
        // 작품 종류가 허용된 값이 아닌 채로 저장돼 있으면 작품을 옮기지 않는다(수정 저장이 검증에 막히지 않도록).
        // 그런 연결은 화면에서도 "포스터 없음"으로 보이고, 이 폼을 저장하면 해제된다(WatchRecordService.update).
        if (wr.getContent() != null && ContentMediaTypes.isValid(wr.getContent().getId().getMediaType())) {
            form.tmdbId = wr.getContent().getId().getTmdbId();
            form.mediaType = wr.getContent().getId().getMediaType();
            // 형식에 맞지 않는 값이 저장돼 있어도 수정 저장이 검증에 막히지 않도록 폼에는 옮기지 않는다.
            form.posterPath = TmdbImagePath.orNull(wr.getContent().getPosterPath());
        }
        return form;
    }

    public WatchRecordSaveCommand toCommand(Long userId) {
        return new WatchRecordSaveCommand(
                title,
                watchedDate,
                tmdbId,
                mediaType,
                posterPath,
                oneLiner,
                immersion,
                story,
                emotions,
                goodPoints,
                badPoints,
                taste,
                rating,
                userId
        );
    }
}
