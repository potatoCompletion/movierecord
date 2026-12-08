package com.my.movierecord.booking.service;

import com.my.movierecord.booking.dto.BookingLink;
import com.my.movierecord.booking.dto.BookingLink.Kind;
import com.my.movierecord.tmdb.dto.NowPlayingItem;
import com.my.movierecord.tmdb.service.TmdbHomeService;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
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
 */
@Service
@RequiredArgsConstructor
public class BookingLinkService {

    static final String CGV_BOOKING = "https://cgv.co.kr/cnm/movieBook/movie";
    static final String LOTTE_BOOKING = "https://www.lottecinema.co.kr/NLCHS/Ticketing";
    static final String MEGABOX_BOOKING = "https://www.megabox.co.kr/booking";
    static final String NAVER_SEARCH = "https://search.naver.com/search.naver";

    private final CinemaMovieCatalog catalog;
    private final TmdbHomeService tmdbHomeService;

    public List<BookingLink> linksFor(Long tmdbId, String title, String originalTitle) {
        List<String> titles = Arrays.asList(title, originalTitle);
        Optional<String> lotteCode = CinemaMovieMatcher.findCode(catalog.lotte(), titles);
        Optional<String> megaboxCode = CinemaMovieMatcher.findCode(catalog.megabox(), titles);

        boolean bookable = lotteCode.isPresent() || megaboxCode.isPresent() || isNowPlaying(tmdbId);
        if (!bookable) {
            return List.of();
        }

        return List.of(
                new BookingLink("CGV", CGV_BOOKING, Kind.MAIN),
                chainLink("롯데시네마", LOTTE_BOOKING, "link_movieCd", lotteCode),
                chainLink("메가박스", MEGABOX_BOOKING, "rpstMovieNo", megaboxCode),
                new BookingLink("기타 영화관", naverSearchUrl(title), Kind.SEARCH));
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
