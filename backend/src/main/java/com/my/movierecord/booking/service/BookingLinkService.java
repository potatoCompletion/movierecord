package com.my.movierecord.booking.service;

import com.my.movierecord.booking.config.CinemaFetchExecutor;
import com.my.movierecord.booking.dto.BookingLink;
import com.my.movierecord.booking.dto.BookingLink.Kind;
import com.my.movierecord.booking.dto.CinemaMovie;
import com.my.movierecord.tmdb.dto.NowPlayingItem;
import com.my.movierecord.tmdb.service.TmdbHomeService;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 영화 상세 페이지의 "예매하기" 드롭다운 링크를 만든다.
 *
 * <p>예매 가능 여부: 롯데시네마·메가박스 예매 가능 목록에 있거나(사전 예매 포함), TMDB 현재 상영작(region=KR)이면
 * 예매 가능으로 본다. 둘 다 아니면 빈 목록을 돌려주고 버튼을 숨긴다.
 *
 * <p>링크: 목록에서 찾은 체인은 영화가 선택된 예매 링크, 못 찾은 체인은 예매 메인으로 보낸다.
 * CGV 는 Cloudflare 가 서버 접근을 막아 영화 번호를 알 수 없으므로 항상 예매 메인이다.
 * 마지막 줄은 여러 영화관 상영 시간을 모아 보여 주는 네이버 검색이다.
 *
 * <p>지연: 두 체인 목록은 전용 풀에서 병렬로 읽고, 둘을 합쳐 {@link #CATALOG_WAIT} 까지만 기다린다.
 * 시간 안에 오지 않은 체인은 이번 요청에서 빈 목록으로 본다(뒤에서 끝난 호출은 캐시를 채운다).
 */
@Service
@Slf4j
public class BookingLinkService {

    static final String CGV_BOOKING = "https://cgv.co.kr/cnm/movieBook/movie";
    static final String LOTTE_BOOKING = "https://www.lottecinema.co.kr/NLCHS/Ticketing";
    static final String MEGABOX_BOOKING = "https://www.megabox.co.kr/booking";
    static final String NAVER_SEARCH = "https://search.naver.com/search.naver";
    static final Duration CATALOG_WAIT = Duration.ofSeconds(6);

    private final CinemaMovieCatalog catalog;
    private final TmdbHomeService tmdbHomeService;
    private final Executor executor;
    private final Duration catalogWait;

    @Autowired
    public BookingLinkService(CinemaMovieCatalog catalog, TmdbHomeService tmdbHomeService,
                              CinemaFetchExecutor fetchExecutor) {
        this(catalog, tmdbHomeService, fetchExecutor.executor(), CATALOG_WAIT);
    }

    BookingLinkService(CinemaMovieCatalog catalog, TmdbHomeService tmdbHomeService,
                       Executor executor, Duration catalogWait) {
        this.catalog = catalog;
        this.tmdbHomeService = tmdbHomeService;
        this.executor = executor;
        this.catalogWait = catalogWait;
    }

    public List<BookingLink> linksFor(Long tmdbId, String title, String originalTitle) {
        return lookup(tmdbId, title, originalTitle).links();
    }

    /**
     * {@link #linksFor}와 같은 링크에, 두 체인 목록을 모두 받았는지를 더해 돌려준다. 한 체인이라도 시간 초과·오류·빈 목록
     * (클라이언트 fallback)이었다면 {@code complete}는 false 다. 그 체인은 영화가 있어도 예매 메인 링크로 나가므로, 호출하는 쪽이
     * 이 결과를 오래 붙잡아 두지 않게 하려는 것이다(예매 링크 API 는 이때 브라우저 캐시를 끈다).
     */
    public Lookup lookup(Long tmdbId, String title, String originalTitle) {
        // 두 체인을 먼저 모두 출발시킨 뒤 기다려야 지연이 합이 아니라 최댓값이 된다.
        CompletableFuture<List<CinemaMovie>> lotte = loadAsync("Lotte Cinema", catalog::lotte);
        CompletableFuture<List<CinemaMovie>> megabox = loadAsync("Megabox", catalog::megabox);

        List<CinemaMovie> lotteMovies = lotte.join();
        List<CinemaMovie> megaboxMovies = megabox.join();
        boolean complete = !lotteMovies.isEmpty() && !megaboxMovies.isEmpty();

        List<String> titles = Arrays.asList(title, originalTitle);
        Optional<String> lotteCode = CinemaMovieMatcher.findCode(lotteMovies, titles);
        Optional<String> megaboxCode = CinemaMovieMatcher.findCode(megaboxMovies, titles);

        boolean bookable = lotteCode.isPresent() || megaboxCode.isPresent() || isNowPlaying(tmdbId);
        if (!bookable) {
            return new Lookup(List.of(), complete);
        }

        return new Lookup(List.of(
                new BookingLink("CGV", CGV_BOOKING, Kind.MAIN),
                chainLink("롯데시네마", LOTTE_BOOKING, "link_movieCd", lotteCode),
                chainLink("메가박스", MEGABOX_BOOKING, "rpstMovieNo", megaboxCode),
                new BookingLink("기타 영화관", naverSearchUrl(title), Kind.SEARCH)), complete);
    }

    /**
     * 예매 링크와, 두 체인 목록을 모두 받았는지 여부.
     *
     * @param links    예매 링크. 예매할 수 없으면 빈 목록
     * @param complete 두 체인 목록을 모두 받았으면 true. 하나라도 시간 초과·오류·빈 목록이면 false
     */
    public record Lookup(List<BookingLink> links, boolean complete) {
        public Lookup {
            links = List.copyOf(links);
        }
    }

    /** 체인 목록을 풀에서 읽는다. 시간 초과·예외·풀 포화는 모두 이번 요청에서 빈 목록으로 본다. */
    private CompletableFuture<List<CinemaMovie>> loadAsync(String chain, Supplier<List<CinemaMovie>> loader) {
        try {
            return CompletableFuture.supplyAsync(loader, executor)
                    .orTimeout(catalogWait.toMillis(), TimeUnit.MILLISECONDS)
                    .exceptionally(t -> {
                        Throwable cause = t instanceof CompletionException && t.getCause() != null ? t.getCause() : t;
                        log.warn("{} bookable movie list unavailable for this request: {}", chain, cause.toString());
                        return List.of();
                    });
        } catch (RejectedExecutionException e) {
            log.warn("{} bookable movie list skipped: fetch pool is full", chain);
            return CompletableFuture.completedFuture(List.of());
        }
    }

    private boolean isNowPlaying(Long tmdbId) {
        return tmdbId != null && tmdbHomeService.getNowPlaying().stream()
                .map(NowPlayingItem::id)
                .anyMatch(tmdbId::equals);
    }

    private static BookingLink chainLink(String cinema, String bookingUrl, String param, Optional<String> code) {
        return code
                .map(c -> new BookingLink(cinema,
                        UriComponentsBuilder.fromUriString(bookingUrl).queryParam(param, c).toUriString(),
                        Kind.DIRECT))
                .orElseGet(() -> new BookingLink(cinema, bookingUrl, Kind.MAIN));
    }

    private static String naverSearchUrl(String title) {
        String query = (title == null ? "영화" : title) + " 예매";
        // 변수로 넘겨야 & 같은 예약 문자까지 퍼센트 인코딩된다.
        return UriComponentsBuilder.fromUriString(NAVER_SEARCH)
                .queryParam("query", "{query}")
                .encode()
                .buildAndExpand(query)
                .toUriString();
    }
}
