package com.my.movierecord.record.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.movie.domain.Content;
import com.my.movierecord.movie.service.ContentService;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.dto.RecordListItem;
import com.my.movierecord.record.dto.RecordPageDto;
import com.my.movierecord.record.exception.RecordAccessDeniedException;
import com.my.movierecord.record.exception.RecordNotFoundException;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 감상 기록 조회·저장. 수정·삭제는 요청한 사용자가 작성자이거나 관리자일 때만 한다(이 클래스가 검사한다).
 * 화면·API 어느 경로든 수정·삭제는 여기의 {@link #update}, {@link #delete} 를 거쳐야 한다.
 */
@Service
@Transactional(readOnly = true)
public class WatchRecordService {

    private static final String ROLE_ADMIN = "ROLE_ADMIN";

    private final WatchRecordRepository watchRecordRepository;
    private final ContentService contentService;
    private final UserRepository userRepository;
    private final TmdbImageUrlProvider images;

    public WatchRecordService(WatchRecordRepository watchRecordRepository,
                              ContentService contentService,
                              UserRepository userRepository,
                              TmdbImageUrlProvider images) {
        this.watchRecordRepository = watchRecordRepository;
        this.contentService = contentService;
        this.userRepository = userRepository;
        this.images = images;
    }

    public RecordPageDto list(Pageable pageable) {
        Page<WatchRecord> page = watchRecordRepository.findAll(pageable);
        List<RecordListItem> items = page.map(wr -> RecordListItem.from(wr, images)).toList();
        return RecordPageDto.of(page, items);
    }

    public WatchRecord get(Long id) {
        return watchRecordRepository.findByIdWithFetch(id)
                .orElseThrow(() -> new RecordNotFoundException(id));
    }

    @Transactional
    public WatchRecord create(WatchRecordSaveCommand command) {
        User user = userRepository.getReferenceById(command.userId());
        Content content = resolveContent(command);
        WatchRecord record = WatchRecord.builder()
                .title(command.title())
                .watchedDate(command.watchedDate())
                .oneLiner(command.oneLiner())
                .immersion(command.immersion())
                .story(command.story())
                .emotions(command.emotions())
                .goodPoints(command.goodPoints())
                .badPoints(command.badPoints())
                .taste(command.taste())
                .rating(command.rating())
                .user(user)
                .content(content)
                .build();
        return watchRecordRepository.save(record);
    }

    /** 로그인한 사용자가 자기 기록을 볼 때의 목록(마이페이지, 기록 목록의 "내 감상평"). 작성자를 저장된 이름 그대로 싣는다. */
    public RecordPageDto listByUser(Long userId, Pageable pageable) {
        Page<WatchRecord> page = watchRecordRepository.findByUserId(userId, pageable);
        List<RecordListItem> items = page.map(wr -> RecordListItem.forOwner(wr, images)).toList();
        return RecordPageDto.of(page, items);
    }

    /**
     * 수정 화면에 채울 기록. 작성자나 관리자가 아니면 {@link RecordAccessDeniedException}.
     */
    public WatchRecord getForEdit(Long id, Long requesterId) {
        return getEditable(id, requesterId);
    }

    /**
     * 기록 전체를 command 값으로 바꾼다. 작품도 command 기준이라, tmdbId 가 없으면 작품 연결을 해제한다.
     * 작품 종류가 허용 밖({@code ContentMediaTypes})인 채로 저장된 기존 연결은 수정 폼에 옮기지 않으므로
     * ({@code RecordForm.fromEntity}) 다음 저장 때 해제된다.
     *
     * @throws RecordAccessDeniedException requesterId 가 작성자도 관리자도 아닐 때(아무것도 바꾸지 않는다)
     */
    @Transactional
    public WatchRecord update(Long id, Long requesterId, WatchRecordSaveCommand command) {
        WatchRecord record = getEditable(id, requesterId);
        Content content = resolveContent(command);
        record.update(
                command.title(),
                command.watchedDate(),
                command.oneLiner(),
                command.immersion(),
                command.story(),
                command.emotions(),
                command.goodPoints(),
                command.badPoints(),
                command.taste(),
                command.rating(),
                content
        );
        return record;
    }

    /**
     * @throws RecordAccessDeniedException requesterId 가 작성자도 관리자도 아닐 때(지우지 않는다)
     */
    @Transactional
    public void delete(Long id, Long requesterId) {
        WatchRecord record = getEditable(id, requesterId);
        watchRecordRepository.delete(record);
    }

    private WatchRecord getEditable(Long id, Long requesterId) {
        WatchRecord record = get(id);
        if (!canEdit(record, requesterId)) {
            throw new RecordAccessDeniedException(id);
        }
        return record;
    }

    /** 수정·삭제 권한 규칙: 작성자이거나 관리자. 비로그인(null)은 false. */
    public static boolean canEdit(WatchRecord record, @Nullable User requester) {
        return requester != null
                && (record.isOwnedBy(requester.getId()) || ROLE_ADMIN.equals(requester.getRole()));
    }

    private boolean canEdit(WatchRecord record, Long requesterId) {
        if (requesterId == null) {
            return false;
        }
        if (record.isOwnedBy(requesterId)) {
            return true;
        }
        return userRepository.findById(requesterId)
                .map(requester -> canEdit(record, requester))
                .orElse(false);
    }

    private Content resolveContent(WatchRecordSaveCommand command) {
        if (command.tmdbId() == null) {
            return null;
        }
        return contentService.findOrCreate(command.tmdbId(), command.mediaType(), command.posterPath());
    }
}
