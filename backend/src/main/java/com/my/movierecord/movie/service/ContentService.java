package com.my.movierecord.movie.service;

import com.my.movierecord.movie.domain.Content;
import com.my.movierecord.movie.domain.ContentId;
import com.my.movierecord.movie.domain.ContentMediaTypes;
import com.my.movierecord.movie.repository.ContentRepository;
import com.my.movierecord.tmdb.image.TmdbImagePath;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ContentService {

    private final ContentRepository contentRepository;

    public ContentService(ContentRepository contentRepository) {
        this.contentRepository = contentRepository;
    }

    /**
     * (tmdbId, mediaType) 에 해당하는 콘텐츠를 찾고, 없으면 posterPath 만 저장해 새로 만든다.
     * 포스터는 TMDB CDN 에서 직접 서빙하므로 이미지를 내려받지 않는다.
     * posterPath 는 TMDB 이미지 경로 형식({@link TmdbImagePath})에 맞을 때만 저장한다.
     *
     * <p>같은 콘텐츠를 두 요청이 동시에 처음 저장할 수 있다. 그래서 새로 만들 때는 키가 겹치면 아무것도 하지 않는
     * {@link ContentRepository#insertIfAbsent} 로 넣고(예외가 나지 않아 호출한 트랜잭션이 롤백 전용이 되지 않는다),
     * 잠금 읽기({@link ContentRepository#findLatestById})로 다시 읽는다. 일반 조회로 다시 읽으면 REPEATABLE READ 에서는
     * 처음 조회 때의 스냅샷을 그대로 보므로 다른 요청이 넣은 행이 보이지 않는다.
     *
     * @throws IllegalArgumentException mediaType 이 {@link ContentMediaTypes} 의 값이 아닐 때
     */
    @Transactional
    public Content findOrCreate(Long tmdbId, String mediaType, String posterPath) {
        if (tmdbId == null || !ContentMediaTypes.isValid(mediaType)) {
            throw new IllegalArgumentException("콘텐츠 식별 정보가 올바르지 않습니다.");
        }
        ContentId id = ContentId.of(tmdbId, mediaType);
        Optional<Content> existing = contentRepository.findById(id);
        if (existing.isPresent()) {
            return existing.get();
        }
        contentRepository.insertIfAbsent(tmdbId, mediaType, TmdbImagePath.orNull(posterPath));
        return contentRepository.findLatestById(id)
                .orElseThrow(() -> new IllegalStateException("콘텐츠를 저장한 뒤 다시 읽지 못했습니다."));
    }
}
