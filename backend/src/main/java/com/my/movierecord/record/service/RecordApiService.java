package com.my.movierecord.record.service;

import com.my.movierecord.api.generated.model.ContentMediaType;
import com.my.movierecord.api.generated.model.RecordEmotion;
import com.my.movierecord.api.generated.model.RecordImmersion;
import com.my.movierecord.api.generated.model.RecordPage;
import com.my.movierecord.api.generated.model.RecordResponse;
import com.my.movierecord.api.generated.model.RecordResponseContent;
import com.my.movierecord.api.generated.model.RecordStory;
import com.my.movierecord.api.generated.model.RecordSummary;
import com.my.movierecord.api.generated.model.RecordTaste;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.common.api.UnauthenticatedException;
import com.my.movierecord.movie.domain.Content;
import com.my.movierecord.movie.domain.ContentMediaTypes;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.dto.RecordForm;
import com.my.movierecord.record.dto.SortOption;
import com.my.movierecord.tmdb.image.PosterSize;
import com.my.movierecord.tmdb.image.TmdbImagePath;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 감상 기록 API({@code /api/records})의 조회·저장. 요청한 사용자를 확정하고 기록을 응답 모델로 바꾼다. 저장과 권한 검사는
 * {@link WatchRecordService}가 한다.
 *
 * <p>사용자는 아이디로 DB 에서 다시 읽고, 없거나 활성 상태가 아니면 비로그인으로 본다({@code GET /api/me}와 같은 기준).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RecordApiService {

    private final WatchRecordService watchRecordService;
    private final UserRepository userRepository;
    private final TmdbImageUrlProvider images;

    public RecordPage list(int page, int size, SortOption sort, @Nullable String username) {
        User viewer = findActiveUser(username).orElse(null);
        Pageable pageable = PageRequest.of(page, size, sort.getSort());
        return toPage(watchRecordService.list(pageable).getPage(), viewer);
    }

    /** @throws UnauthenticatedException 로그인하지 않았을 때 */
    public RecordPage listMine(int page, int size, SortOption sort, @Nullable String username) {
        User viewer = requireActiveUser(username);
        Pageable pageable = PageRequest.of(page, size, sort.getSort());
        return toPage(watchRecordService.listByUser(viewer.getId(), pageable).getPage(), viewer);
    }

    public RecordResponse get(Long id, @Nullable String username) {
        User viewer = findActiveUser(username).orElse(null);
        return toResponse(watchRecordService.get(id), viewer);
    }

    @Transactional
    public RecordResponse create(RecordForm form, @Nullable String username) {
        User author = requireActiveUser(username);
        return toResponse(watchRecordService.create(form.toCommand(author.getId())), author);
    }

    @Transactional
    public RecordResponse update(Long id, RecordForm form, @Nullable String username) {
        User requester = requireActiveUser(username);
        return toResponse(watchRecordService.update(id, requester.getId(), form.toCommand(null)), requester);
    }

    @Transactional
    public void delete(Long id, @Nullable String username) {
        watchRecordService.delete(id, requireActiveUser(username).getId());
    }

    /** 입력 오류를 알리기 전에 부른다. 기록이 없거나 수정할 수 없으면 {@link #update}와 같은 예외를 던진다. */
    public void checkEditable(Long id, @Nullable String username) {
        watchRecordService.getForEdit(id, requireActiveUser(username).getId());
    }

    private Optional<User> findActiveUser(@Nullable String username) {
        return username == null
                ? Optional.empty()
                : userRepository.findByUsername(username).filter(user -> user.getStatus() == UserStatus.ACTIVE);
    }

    private User requireActiveUser(@Nullable String username) {
        return findActiveUser(username)
                .orElseThrow(() -> new UnauthenticatedException("no active user for this request"));
    }

    private RecordPage toPage(Page<WatchRecord> page, @Nullable User viewer) {
        List<RecordSummary> content = page.getContent().stream().map(record -> toSummary(record, viewer)).toList();
        return new RecordPage(content, page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages(),
                page.isFirst(), page.isLast());
    }

    private RecordSummary toSummary(WatchRecord record, @Nullable User viewer) {
        return new RecordSummary(record.getId(), record.getTitle(), record.getWatchedDate(),
                record.getRating().doubleValue(), toEmotions(record), record.getUser().getPublicNickname(),
                WatchRecordService.canEdit(record, viewer))
                .thumbnailUrl(thumbnailUrl(record))
                .oneLiner(blankToNull(record.getOneLiner()));
    }

    private RecordResponse toResponse(WatchRecord record, @Nullable User viewer) {
        return new RecordResponse(record.getId(), record.getTitle(), record.getWatchedDate(),
                record.getRating().doubleValue(), RecordImmersion.fromValue(record.getImmersion().name()),
                RecordStory.fromValue(record.getStory().name()), toEmotions(record),
                RecordTaste.fromValue(record.getTaste().name()), record.getUser().getPublicNickname(),
                WatchRecordService.canEdit(record, viewer))
                .thumbnailUrl(thumbnailUrl(record))
                .oneLiner(blankToNull(record.getOneLiner()))
                .goodPoints(blankToNull(record.getGoodPoints()))
                .badPoints(blankToNull(record.getBadPoints()))
                .content(toContent(record.getContent()));
    }

    private @Nullable String thumbnailUrl(WatchRecord record) {
        return record.getContent() == null
                ? null
                : images.poster(record.getContent().getPosterPath(), PosterSize.W342);
    }

    /** 저장된 집합은 순서가 없으므로 enum 선언 순서로 정렬해 응답이 요청마다 달라지지 않게 한다. */
    private static List<RecordEmotion> toEmotions(WatchRecord record) {
        return record.getEmotions().stream()
                .sorted()
                .map(emotion -> RecordEmotion.fromValue(emotion.name()))
                .toList();
    }

    /** 작품 종류가 movie·tv 가 아닌 예전 연결은 싣지 않는다({@link RecordForm#fromEntity}와 같은 기준). */
    private static @Nullable RecordResponseContent toContent(@Nullable Content content) {
        if (content == null || !ContentMediaTypes.isValid(content.getId().getMediaType())) {
            return null;
        }
        return new RecordResponseContent(content.getId().getTmdbId(),
                ContentMediaType.fromValue(content.getId().getMediaType()))
                .posterPath(TmdbImagePath.orNull(content.getPosterPath()));
    }

    private static @Nullable String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
