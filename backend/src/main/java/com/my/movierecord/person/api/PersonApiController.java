package com.my.movierecord.person.api;

import com.my.movierecord.api.generated.api.PersonApi;
import com.my.movierecord.api.generated.model.PersonDetail;
import com.my.movierecord.common.api.ApiController;
import com.my.movierecord.person.service.PersonDetailService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;

/**
 * {@code GET /api/people/{personId}}. 계약은 {@code api/openapi.yaml}이고, 매핑은 생성된 {@link PersonApi}가 갖는다.
 *
 * <p>인물 상세는 핵심 콘텐츠라 TMDB 오류는 예외로 전파돼 {@code ApiExceptionHandler}가 상태 코드로 바꾼다
 * (TMDB 404 → 404, 401·403 등 → 502, 429·5xx·타임아웃·서킷 오픈 → 503).
 */
@RequiredArgsConstructor
@ApiController
public class PersonApiController implements PersonApi {

    private final PersonDetailService personDetailService;

    @Override
    public ResponseEntity<PersonDetail> getPerson(Long personId) {
        return ResponseEntity.ok(personDetailService.getPerson(personId));
    }
}
