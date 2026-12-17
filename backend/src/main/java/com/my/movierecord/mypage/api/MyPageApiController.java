package com.my.movierecord.mypage.api;

import com.my.movierecord.api.generated.api.MyPageApi;
import com.my.movierecord.api.generated.model.CurrentUser;
import com.my.movierecord.api.generated.model.MyStats;
import com.my.movierecord.api.generated.model.NicknameAvailability;
import com.my.movierecord.api.generated.model.NicknameAvailability.ReasonEnum;
import com.my.movierecord.api.generated.model.NicknameUpdateRequest;
import com.my.movierecord.auth.dto.NicknameUpdateForm;
import com.my.movierecord.common.api.ApiController;
import com.my.movierecord.common.api.ApiProblems;
import com.my.movierecord.common.api.ApiProblems.FieldViolation;
import com.my.movierecord.common.api.FieldValidationException;
import com.my.movierecord.mypage.service.MyPageApiService;
import jakarta.validation.Validator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;

/**
 * 마이페이지 API({@code /api/me/stats}, {@code /api/me/nickname*}). 계약은 {@code api/openapi.yaml}이다.
 *
 * <p>닉네임 규칙과 문구는 서버 렌더링 폼과 같은 {@link NicknameUpdateForm} 한곳에만 있다. 대상은 항상 인증 정보의 사용자다.
 */
@RequiredArgsConstructor
@ApiController
public class MyPageApiController implements MyPageApi {

    private final MyPageApiService myPageApiService;
    private final Validator validator;

    @Override
    public ResponseEntity<MyStats> getMyStats() {
        return ResponseEntity.ok(myPageApiService.stats(currentUsername()));
    }

    /** 액세스 토큰은 다시 발급하지 않는다. 현재 사용자 API 가 닉네임을 DB 에서 읽으므로 토큰의 옛 클레임은 쓰이지 않는다. */
    @Override
    public ResponseEntity<CurrentUser> updateMyNickname(NicknameUpdateRequest nicknameUpdateRequest) {
        String nickname = nicknameUpdateRequest.getNickname();
        List<FieldViolation> errors = violationsOf(nickname);
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }
        return ResponseEntity.ok(myPageApiService.changeNickname(currentUsername(), nickname));
    }

    @Override
    public ResponseEntity<NicknameAvailability> checkMyNicknameAvailability(String nickname) {
        if (!violationsOf(nickname).isEmpty()) {
            return ResponseEntity.ok(
                    new NicknameAvailability(false, ReasonEnum.INVALID_FORMAT, "유효하지 않은 닉네임 형식입니다."));
        }
        return ResponseEntity.ok(myPageApiService.isNicknameAvailable(currentUsername(), nickname)
                ? new NicknameAvailability(true, ReasonEnum.OK, "사용 가능한 닉네임입니다.")
                : new NicknameAvailability(false, ReasonEnum.TAKEN, "이미 사용 중인 닉네임입니다."));
    }

    /**
     * 생성된 모델의 {@code @Valid}는 {@code nickname}이 없을 때 먼저 실패한다. 그 경우에도 오류 목록은 {@link NicknameUpdateForm}
     * 규칙으로 다시 만들어 검증기 기본 문구가 나가지 않게 한다({@code RecordApiController}와 같은 방식).
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleInvalidBody(MethodArgumentNotValidException ex) {
        List<FieldViolation> errors = ex.getBindingResult().getTarget() instanceof NicknameUpdateRequest request
                ? violationsOf(request.getNickname())
                : List.of();
        if (errors.isEmpty()) {
            errors = ApiProblems.violationsOf(ex.getBindingResult());
        }
        return ResponseEntity.badRequest().body(ApiProblems.validationFailed(errors));
    }

    private List<FieldViolation> violationsOf(@Nullable String nickname) {
        NicknameUpdateForm form = new NicknameUpdateForm();
        form.setNickname(nickname);
        return ApiProblems.violationsOf(validator.validate(form));
    }

    /** 로그인한 사용자의 아이디. 비로그인이면 null. */
    private static @Nullable String currentUsername() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof UserDetails principal
                ? principal.getUsername()
                : null;
    }
}
