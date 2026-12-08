package com.my.movierecord.booking.service;

import com.my.movierecord.booking.dto.BookingLink;
import com.my.movierecord.booking.dto.BookingLink.Kind;
import com.my.movierecord.booking.dto.CinemaMovie;
import com.my.movierecord.tmdb.dto.NowPlayingItem;
import com.my.movierecord.tmdb.service.TmdbHomeService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class BookingLinkServiceTest {

    @Mock
    CinemaMovieCatalog catalog;

    @Mock
    TmdbHomeService tmdbHomeService;

    BookingLinkService service;

    @BeforeEach
    void setUp() {
        service = new BookingLinkService(catalog, tmdbHomeService);
    }

    private static NowPlayingItem nowPlaying(long id) {
        return new NowPlayingItem(id, "제목", "Title", null, null);
    }

    @Test
    void 상영중도_아니고_어느_영화관에도_없으면_링크가_없다() {
        given(catalog.lotte()).willReturn(List.of(new CinemaMovie("1", "다른 영화")));
        given(catalog.megabox()).willReturn(List.of());
        given(tmdbHomeService.getNowPlaying()).willReturn(List.of(nowPlaying(99L)));

        assertThat(service.linksFor(10L, "오래된 영화", "Old Movie")).isEmpty();
    }

    @Test
    void 매칭된_영화관은_영화가_선택된_링크를_주고_나머지는_예매_메인으로_보낸다() {
        given(catalog.lotte()).willReturn(List.of(new CinemaMovie("25121", "폭설")));
        given(catalog.megabox()).willReturn(List.of(new CinemaMovie("26078700", "다른 영화")));

        List<BookingLink> links = service.linksFor(10L, "폭설", "Snowstorm");

        assertThat(links).extracting(BookingLink::cinema)
                .containsExactly("CGV", "롯데시네마", "메가박스", "기타 영화관");
        assertThat(links).extracting(BookingLink::kind)
                .containsExactly(Kind.MAIN, Kind.DIRECT, Kind.MAIN, Kind.SEARCH);
        assertThat(links.get(0).url()).isEqualTo("https://cgv.co.kr/cnm/movieBook/movie");
        assertThat(links.get(1).url()).isEqualTo("https://www.lottecinema.co.kr/NLCHS/Ticketing?link_movieCd=25121");
        assertThat(links.get(2).url()).isEqualTo("https://www.megabox.co.kr/booking");
    }

    @Test
    void 메가박스에_매칭되면_rpstMovieNo로_연결한다() {
        given(catalog.lotte()).willReturn(List.of());
        given(catalog.megabox()).willReturn(List.of(new CinemaMovie("26078700", "어벤져스: 둠스데이")));

        List<BookingLink> links = service.linksFor(10L, "어벤져스: 둠스데이", "Avengers: Doomsday");

        assertThat(links.get(2).url()).isEqualTo("https://www.megabox.co.kr/booking?rpstMovieNo=26078700");
        assertThat(links.get(2).kind()).isEqualTo(Kind.DIRECT);
    }

    @Test
    void 영화관_목록에_없어도_TMDB_현재_상영작이면_예매_메인_링크를_준다() {
        given(catalog.lotte()).willReturn(List.of());
        given(catalog.megabox()).willReturn(List.of());
        given(tmdbHomeService.getNowPlaying()).willReturn(List.of(nowPlaying(10L)));

        List<BookingLink> links = service.linksFor(10L, "독립영화", "Indie");

        assertThat(links).extracting(BookingLink::kind)
                .containsExactly(Kind.MAIN, Kind.MAIN, Kind.MAIN, Kind.SEARCH);
    }

    @Test
    void 네이버_검색어는_제목과_예매를_URL_인코딩해_넣는다() {
        given(catalog.lotte()).willReturn(List.of(new CinemaMovie("1", "A&B 영화")));
        given(catalog.megabox()).willReturn(List.of());

        List<BookingLink> links = service.linksFor(10L, "A&B 영화", null);

        assertThat(links.get(3).url())
                .isEqualTo("https://search.naver.com/search.naver?query=A%26B%20%EC%98%81%ED%99%94%20%EC%98%88%EB%A7%A4");
    }
}
