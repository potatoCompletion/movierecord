package com.my.movierecord.booking.service;

import com.my.movierecord.booking.client.LotteCinemaClient;
import com.my.movierecord.booking.client.MegaboxClient;
import com.my.movierecord.booking.dto.CinemaMovie;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * 체인별 예매 가능 영화 목록을 캐시한다. 상세 페이지마다 외부 호출이 생기지 않도록 목록 전체를 한 키로 둔다.
 * 클라이언트 fallback 이 돌려준 빈 목록은 캐시하지 않는다. 장애가 TTL 동안 고정되지 않고 다음 요청에서 다시 시도한다
 * (연속 실패는 서킷브레이커가 막는다).
 */
@Service
@RequiredArgsConstructor
public class CinemaMovieCatalog {

    private final LotteCinemaClient lotteCinemaClient;
    private final MegaboxClient megaboxClient;

    @Cacheable(value = "lotteBookableMovies", key = "'default'", unless = "#result.isEmpty()")
    public List<CinemaMovie> lotte() {
        return lotteCinemaClient.getBookableMovies();
    }

    @Cacheable(value = "megaboxBookableMovies", key = "'default'", unless = "#result.isEmpty()")
    public List<CinemaMovie> megabox() {
        return megaboxClient.getBookableMovies();
    }
}
