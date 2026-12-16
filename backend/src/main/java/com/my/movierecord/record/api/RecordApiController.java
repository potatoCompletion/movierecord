package com.my.movierecord.record.api;

import com.my.movierecord.api.generated.api.RecordsApi;
import com.my.movierecord.api.generated.model.RecordEmotion;
import com.my.movierecord.api.generated.model.RecordPage;
import com.my.movierecord.api.generated.model.RecordRequest;
import com.my.movierecord.api.generated.model.RecordResponse;
import com.my.movierecord.common.api.ApiController;
import com.my.movierecord.common.api.ApiProblems;
import com.my.movierecord.common.api.ApiProblems.FieldViolation;
import com.my.movierecord.common.api.FieldValidationException;
import com.my.movierecord.record.dto.RecordForm;
import com.my.movierecord.record.dto.SortOption;
import com.my.movierecord.record.enums.Emotion;
import com.my.movierecord.record.enums.Immersion;
import com.my.movierecord.record.enums.Story;
import com.my.movierecord.record.enums.Taste;
import com.my.movierecord.record.service.RecordApiService;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpMethod;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * 감상 기록 API({@code /api/records}). 계약은 {@code api/openapi.yaml}이다.
 *
 * <p>입력 규칙과 문구는 서버 렌더링 폼과 같은 {@link RecordForm} 한곳에만 있다. 작성자·요청자는 항상 인증 정보에서 정한다.
 */
@RequiredArgsConstructor
@ApiController
public class RecordApiController implements RecordsApi {

    private static final String FILTER_MINE = "mine";
    private static final String LOCATION_PREFIX = "/api/records/";

    private final RecordApiService recordApiService;
    private final Validator validator;

    /**
     * 수정 요청은 본문을 읽기 전에 권한부터 본다({@code @ModelAttribute} 메서드는 핸들러 인자를 만들기 전에 돈다). 그래야 본문이
     * JSON 으로 읽히지 않거나 규칙에 어긋나도 없는 기록(404)·권한 없음(403)을 먼저 알린다. 서버 렌더링 화면과 같은 순서다.
     * 실제 수정 때의 권한 검사는 저장과 같은 트랜잭션에서 {@code WatchRecordService.update}가 다시 한다.
     */
    @ModelAttribute
    public void checkEditableBeforeReadingBody(HttpMethod method,
                                               @PathVariable(name = "recordId", required = false) @Min(1) Long recordId) {
        if (HttpMethod.PUT.equals(method)) {
            recordApiService.checkEditable(recordId, currentUsername());
        }
    }

    /** 허용되지 않은 {@code sort}·{@code filter}는 스펙의 pattern 검증이 먼저 400 으로 거른다. */
    @Override
    public ResponseEntity<RecordPage> listRecords(Integer page, Integer size, String sort, String filter) {
        SortOption sortOption = SortOption.from(sort);
        String username = currentUsername();
        return ResponseEntity.ok(FILTER_MINE.equals(filter)
                ? recordApiService.listMine(page, size, sortOption, username)
                : recordApiService.list(page, size, sortOption, username));
    }

    @Override
    public ResponseEntity<RecordResponse> getRecord(Long recordId) {
        return ResponseEntity.ok(recordApiService.get(recordId, currentUsername()));
    }

    @Override
    public ResponseEntity<RecordResponse> createRecord(RecordRequest recordRequest) {
        RecordResponse created = recordApiService.create(validForm(recordRequest), currentUsername());
        return ResponseEntity.created(URI.create(LOCATION_PREFIX + created.getId())).body(created);
    }

    @Override
    public ResponseEntity<RecordResponse> updateRecord(Long recordId, RecordRequest recordRequest) {
        return ResponseEntity.ok(recordApiService.update(recordId, validForm(recordRequest), currentUsername()));
    }

    @Override
    public ResponseEntity<Void> deleteRecord(Long recordId) {
        recordApiService.delete(recordId, currentUsername());
        return ResponseEntity.noContent().build();
    }

    /**
     * 생성된 모델의 {@code @Valid}는 필수 필드가 빠졌을 때 먼저 실패한다. 그 경우에도 오류 목록은 {@link RecordForm} 규칙으로 다시
     * 만들어, 검증기 기본 문구가 나가지 않고 다른 필드의 오류도 함께 알린다({@code AuthApiController}의 회원가입과 같은 방식).
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleInvalidBody(MethodArgumentNotValidException ex) {
        List<FieldViolation> errors = ex.getBindingResult().getTarget() instanceof RecordRequest request
                ? violationsOf(toForm(request))
                : List.of();
        if (errors.isEmpty()) {
            errors = ApiProblems.violationsOf(ex.getBindingResult());
        }
        return ResponseEntity.badRequest().body(ApiProblems.validationFailed(errors));
    }

    private RecordForm validForm(RecordRequest request) {
        RecordForm form = toForm(request);
        List<FieldViolation> errors = violationsOf(form);
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }
        return form;
    }

    /** {@code errors[].field}는 요청 필드 이름이어야 하므로, 폼 내부 이름(작품 선택 검사)은 {@code mediaType}으로 바꾼다. */
    private List<FieldViolation> violationsOf(RecordForm form) {
        return ApiProblems.violationsOf(validator.validate(form)).stream()
                .map(error -> RecordForm.CONTENT_SELECTION_FIELD.equals(error.field())
                        ? new FieldViolation("mediaType", error.code(), error.message())
                        : error)
                .toList();
    }

    private static RecordForm toForm(RecordRequest request) {
        RecordForm form = new RecordForm();
        form.setTitle(request.getTitle());
        form.setWatchedDate(request.getWatchedDate());
        form.setTmdbId(request.getTmdbId());
        form.setMediaType(request.getMediaType() == null ? null : request.getMediaType().getValue());
        form.setPosterPath(request.getPosterPath());
        form.setOneLiner(request.getOneLiner());
        form.setImmersion(request.getImmersion() == null ? null : Immersion.valueOf(request.getImmersion().getValue()));
        form.setStory(request.getStory() == null ? null : Story.valueOf(request.getStory().getValue()));
        form.setEmotions(toEmotions(request.getEmotions()));
        form.setGoodPoints(request.getGoodPoints());
        form.setBadPoints(request.getBadPoints());
        form.setTaste(request.getTaste() == null ? null : Taste.valueOf(request.getTaste().getValue()));
        form.setRating(request.getRating());
        return form;
    }

    /** null 원소는 그대로 옮겨 {@link RecordForm} 검증이 거르게 한다. */
    private static @Nullable Set<Emotion> toEmotions(@Nullable List<RecordEmotion> emotions) {
        if (emotions == null) {
            return null;
        }
        Set<Emotion> result = new HashSet<>();
        for (RecordEmotion emotion : emotions) {
            result.add(emotion == null ? null : Emotion.valueOf(emotion.getValue()));
        }
        return result;
    }

    /** 로그인한 사용자의 아이디. 비로그인이면 null. */
    private static @Nullable String currentUsername() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof UserDetails principal
                ? principal.getUsername()
                : null;
    }
}
