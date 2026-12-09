package com.my.movierecord.person.service;

import com.my.movierecord.api.generated.model.ContentMediaType;
import com.my.movierecord.api.generated.model.FilmographyItem;
import com.my.movierecord.api.generated.model.PersonDetail;
import com.my.movierecord.common.api.ContentNotFoundException;
import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbPersonDetail;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * {@code GET /api/people/{personId}} 응답을 만든다. 성공 응답만 {@value #CACHE} 캐시에 담는다.
 *
 * <p>TMDB 오류, "인물 없음", 깨진 응답은 예외로 끝나므로 캐시에 남지 않는다. 캐시 저장소(Redis) 장애나 저장된 값의
 * 역직렬화 실패는 {@code CacheConfig}의 오류 처리기가 캐시 미스로 바꿔, 이 메서드가 TMDB를 직접 부르고 다시 저장한다.
 *
 * <p>TMDB 언어는 {@code ko-KR}로 고정이라 키는 인물 ID 하나다. 언어나 지역을 파라미터로 받게 되면 키에 넣어야 한다.
 * SSR 인물 화면({@code PersonDetailController})은 이 캐시를 쓰지 않는다.
 */
@Service
@RequiredArgsConstructor
public class PersonDetailService {

    /**
     * 캐시 이름. 끝의 버전은 이 캐시 값의 형식 버전이다(전역 {@code CacheConfig.CACHE_VERSION}과 별개).
     * 값은 API 응답 모델 {@link PersonDetail}을 그대로 담으므로, {@code api/openapi.yaml}의 {@code PersonDetail}·
     * {@code FilmographyItem} 스키마나 값의 의미(예: 이미지 URL 크기)가 바뀌면 이 버전을 올려 옛 값을 버린다.
     */
    public static final String CACHE = "personDetail.v1";

    private final TmdbClient tmdbClient;

    /**
     * 같은 인물을 동시에 처음 조회하는 요청들이 TMDB를 한 번만 부르게 하는 진행 중 호출 목록(앱 인스턴스 하나 기준).
     *
     * <p>{@code @Cacheable(sync = true)}는 쓰지 않는다. Spring Data Redis 4 의 기본(잠금 없는) 캐시 writer 에서는
     * 동시 미스를 묶어 주지 않고, 저장된 값이 깨져 역직렬화가 실패하면 원래 메서드만 부르고 다시 저장하지 않는다.
     */
    private final ConcurrentMap<Long, CompletableFuture<PersonDetail>> inFlight = new ConcurrentHashMap<>();

    @Cacheable(cacheNames = CACHE, key = "#personId")
    public PersonDetail getPerson(long personId) {
        CompletableFuture<PersonDetail> mine = new CompletableFuture<>();
        CompletableFuture<PersonDetail> running = inFlight.putIfAbsent(personId, mine);
        if (running != null) {
            return await(running);
        }
        try {
            PersonDetail result = load(personId);
            mine.complete(result);
            return result;
        } catch (RuntimeException | Error e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            inFlight.remove(personId, mine);
        }
    }

    private PersonDetail load(long personId) {
        TmdbPersonDetail detail = tmdbClient.getPersonDetail(personId);
        if (detail == null) {
            throw new ContentNotFoundException();
        }
        // id·name 은 스펙상 필수라 없으면 응답할 수 없는 깨진 업스트림 응답이다. 캐시하지 않고 502 로 끝낸다.
        // 필모그래피 0편은 신인처럼 정상일 수 있어 그대로 캐시한다.
        if (detail.id() == null || detail.name() == null) {
            throw new ExternalApiClientException("tmdb", null, "TMDB person response without id or name");
        }
        return toModel(detail);
    }

    private static PersonDetail await(CompletableFuture<PersonDetail> running) {
        try {
            return running.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            if (e.getCause() instanceof Error cause) {
                throw cause;
            }
            throw e;
        }
    }

    private static PersonDetail toModel(TmdbPersonDetail detail) {
        List<FilmographyItem> filmography = detail.filmography() == null ? List.of()
                : detail.filmography().stream().map(PersonDetailService::toModel).toList();
        return new PersonDetail(detail.id(), detail.name(), filmography)
                .profileUrl(detail.profileUrl())
                .knownForDepartment(detail.knownForDepartment())
                .birthday(detail.birthday())
                .biography(detail.biography());
    }

    private static FilmographyItem toModel(TmdbPersonDetail.FilmographyItem item) {
        // 페이지(person-detail.html)와 같은 규칙: movie가 아니면 tv로 본다.
        ContentMediaType mediaType = "movie".equals(item.mediaType()) ? ContentMediaType.MOVIE : ContentMediaType.TV;
        return new FilmographyItem(item.tmdbId(), mediaType)
                .title(item.title())
                .year(item.year())
                .posterUrl(item.posterUrl());
    }
}
