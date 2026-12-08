package com.my.movierecord.booking.client;

import com.my.movierecord.booking.dto.CinemaMovie;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 메가박스 예매 가능 영화 목록 클라이언트.
 *
 * <p>공개 API 가 아니라 메가박스 웹사이트 영화 목록 화면이 쓰는 내부 엔드포인트다.
 * 메가박스 robots.txt 는 전체 경로를 Disallow 하므로, 캐시(6시간)로 호출을 최소화하고 한 번에 한 페이지만 읽는다.
 * 실패하면 빈 목록으로 degrade 하고 상세 페이지는 예매 메인 링크로 대신한다.
 * 본문이 비었거나 {@code movieList} 가 없으면 구조가 바뀐 것으로 보고 예외를 던져 fallback 경고와 서킷 집계에 잡히게 한다.
 * onairYn=Y 목록은 상영 중 작품과 사전 예매 중 작품을 함께 돌려주며, bokdAbleYn=Y 만 남긴다.
 */
@Component
@Slf4j
public class MegaboxClient {

    private static final String INSTANCE = "megaboxApi";
    private static final String MOVIE_LIST_PATH = "/on/oh/oha/Movie/selectMovieList.do";

    private final RestClient restClient;

    public MegaboxClient(@Qualifier("megaboxRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    @Bulkhead(name = INSTANCE)
    @CircuitBreaker(name = INSTANCE)
    @Retry(name = INSTANCE, fallbackMethod = "getBookableMoviesFallback")
    @SuppressWarnings("unchecked")
    public List<CinemaMovie> getBookableMovies() {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("currentPage", "1");
        request.put("recordCountPerPage", "100");
        request.put("pageType", "ticketing");
        request.put("ibxMovieNmSearch", "");
        request.put("onairYn", "Y");
        request.put("specialType", "");
        request.put("specialYn", "N");

        Map<String, Object> raw = restClient.post()
                .uri(MOVIE_LIST_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});

        if (raw == null) {
            throw new IllegalStateException("unexpected Megabox response shape: empty body");
        }
        if (!(raw.get("movieList") instanceof List<?> items)) {
            throw new IllegalStateException("unexpected Megabox response shape: movieList missing");
        }
        return items.stream()
                .filter(Map.class::isInstance)
                .map(item -> (Map<String, Object>) item)
                .filter(item -> "Y".equals(item.get("bokdAbleYn")))
                .filter(item -> item.get("rpstMovieNo") instanceof String && item.get("movieNm") instanceof String)
                .map(item -> new CinemaMovie((String) item.get("rpstMovieNo"), (String) item.get("movieNm")))
                .toList();
    }

    @SuppressWarnings("unused")
    private List<CinemaMovie> getBookableMoviesFallback(Throwable t) {
        log.warn("Megabox movie list fetch failed: {}", t.toString());
        return List.of();
    }
}
