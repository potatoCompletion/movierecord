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
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 롯데시네마 예매 가능 영화 목록 클라이언트.
 *
 * <p>공개 API 가 아니라 롯데시네마 웹사이트가 쓰는 내부 엔드포인트다(robots.txt 는 전체 허용).
 * 예고 없이 바뀔 수 있으므로 실패하면 빈 목록으로 degrade 하고, 상세 페이지는 예매 메인 링크로 대신한다.
 * 본문이 비었거나 {@code Movies.Items} 가 없으면 구조가 바뀐 것으로 보고 예외를 던진다.
 * 그래야 fallback 이 경고를 남기고 서킷브레이커가 실패로 집계한다(목록이 비어 있는 정상 응답은 예외가 아니다).
 * 현재 상영작(moviePlayYN=Y)과 개봉 예정작(N)을 모두 읽어 사전 예매작까지 포함하고, BookingYN=Y 만 남긴다.
 * 응답이 JSON 인데 Content-Type 이 text/html 로 오므로, 바이트로 받아 직접 파싱한다.
 * 문자열로 받으면 charset 이 빠진 응답에서 한글이 ISO-8859-1 로 깨진다(JSON 바이트는 Jackson 이 UTF-8 로 읽는다).
 */
@Component
@Slf4j
public class LotteCinemaClient {

    private static final String INSTANCE = "lotteCinemaApi";
    private static final String MOVIE_DATA_PATH = "/LCWS/Movie/MovieData.aspx";
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public LotteCinemaClient(@Qualifier("lotteCinemaRestClient") RestClient restClient, ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    @Bulkhead(name = INSTANCE)
    @CircuitBreaker(name = INSTANCE)
    @Retry(name = INSTANCE, fallbackMethod = "getBookableMoviesFallback")
    public List<CinemaMovie> getBookableMovies() {
        Map<String, CinemaMovie> byCode = new LinkedHashMap<>();
        for (CinemaMovie movie : fetch("Y", "1")) {
            byCode.putIfAbsent(movie.code(), movie);
        }
        for (CinemaMovie movie : fetch("N", "5")) {
            byCode.putIfAbsent(movie.code(), movie);
        }
        return List.copyOf(byCode.values());
    }

    @SuppressWarnings("unused")
    private List<CinemaMovie> getBookableMoviesFallback(Throwable t) {
        log.warn("Lotte Cinema movie list fetch failed: {}", t.toString());
        return List.of();
    }

    @SuppressWarnings("unchecked")
    private List<CinemaMovie> fetch(String moviePlayYn, String orderType) {
        Map<String, Object> param = new LinkedHashMap<>();
        param.put("MethodName", "GetMoviesToBe");
        param.put("channelType", "HO");
        param.put("osType", "W");
        param.put("osVersion", "");
        param.put("multiLanguageID", "KR");
        param.put("division", 1);
        param.put("moviePlayYN", moviePlayYn);
        param.put("orderType", orderType);
        param.put("blockSize", 100);
        param.put("pageNo", 1);
        param.put("memberOnNo", "");

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("paramList", objectMapper.writeValueAsString(param));

        byte[] body = restClient.post()
                .uri(MOVIE_DATA_PATH)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(byte[].class);
        if (body == null || body.length == 0) {
            throw new IllegalStateException("unexpected Lotte Cinema response shape: empty body");
        }

        Map<String, Object> root = objectMapper.readValue(body, MAP);
        if (root == null || !(root.get("Movies") instanceof Map<?, ?> movies)
                || !(movies.get("Items") instanceof List<?> items)) {
            throw new IllegalStateException("unexpected Lotte Cinema response shape: Movies.Items missing");
        }
        return items.stream()
                .filter(Map.class::isInstance)
                .map(item -> (Map<String, Object>) item)
                .filter(item -> "Y".equals(item.get("BookingYN")))
                .filter(item -> item.get("RepresentationMovieCode") instanceof String
                        && item.get("MovieNameKR") instanceof String)
                .map(item -> new CinemaMovie((String) item.get("RepresentationMovieCode"),
                        (String) item.get("MovieNameKR")))
                .toList();
    }
}
