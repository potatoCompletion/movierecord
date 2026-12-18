package com.my.movierecord.booking.service;

import com.my.movierecord.booking.config.CinemaFetchExecutor;
import com.my.movierecord.booking.dto.BookingLink;
import com.my.movierecord.booking.dto.BookingLink.Kind;
import com.my.movierecord.booking.dto.CinemaMovie;
import com.my.movierecord.tmdb.dto.NowPlayingItem;
import com.my.movierecord.tmdb.service.TmdbHomeService;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
        // 기본은 호출 스레드에서 바로 실행해 매칭 규칙만 본다. 병렬·시간 초과는 아래에서 실제 풀로 검증한다.
        service = new BookingLinkService(catalog, tmdbHomeService, Runnable::run, Duration.ofSeconds(1));
    }

    private static NowPlayingItem nowPlaying(long id) {
        return new NowPlayingItem(id, "제목", "Title", null, null);
    }

    @Test
    void 상영중도_아니고_어느_영화관에도_없으면_링크가_없다() {
        given(catalog.lotte()).willReturn(List.of(new CinemaMovie("1", "다른 영화")));
        given(catalog.megabox()).willReturn(List.of());
        given(tmdbHomeService.getNowPlaying()).willReturn(List.of(nowPlaying(99L)));

        assertThat(service.lookup(10L, "오래된 영화", "Old Movie").links()).isEmpty();
    }

    @Test
    void 매칭된_영화관은_영화가_선택된_링크를_주고_나머지는_예매_메인으로_보낸다() {
        given(catalog.lotte()).willReturn(List.of(new CinemaMovie("25121", "폭설")));
        given(catalog.megabox()).willReturn(List.of(new CinemaMovie("26078700", "다른 영화")));

        List<BookingLink> links = service.lookup(10L, "폭설", "Snowstorm").links();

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

        List<BookingLink> links = service.lookup(10L, "어벤져스: 둠스데이", "Avengers: Doomsday").links();

        assertThat(links.get(2).url()).isEqualTo("https://www.megabox.co.kr/booking?rpstMovieNo=26078700");
        assertThat(links.get(2).kind()).isEqualTo(Kind.DIRECT);
    }

    @Test
    void 영화관_목록에_없어도_TMDB_현재_상영작이면_예매_메인_링크를_준다() {
        given(catalog.lotte()).willReturn(List.of());
        given(catalog.megabox()).willReturn(List.of());
        given(tmdbHomeService.getNowPlaying()).willReturn(List.of(nowPlaying(10L)));

        List<BookingLink> links = service.lookup(10L, "독립영화", "Indie").links();

        assertThat(links).extracting(BookingLink::kind)
                .containsExactly(Kind.MAIN, Kind.MAIN, Kind.MAIN, Kind.SEARCH);
    }

    @Test
    void 네이버_검색어는_제목과_예매를_URL_인코딩해_넣는다() {
        given(catalog.lotte()).willReturn(List.of(new CinemaMovie("1", "A&B 영화")));
        given(catalog.megabox()).willReturn(List.of());

        List<BookingLink> links = service.lookup(10L, "A&B 영화", null).links();

        assertThat(links.get(3).url())
                .isEqualTo("https://search.naver.com/search.naver?query=A%26B%20%EC%98%81%ED%99%94%20%EC%98%88%EB%A7%A4");
    }

    @Test
    void 두_체인_목록을_병렬로_읽는다() {
        // 롯데 조회는 메가박스 조회가 시작될 때까지 기다린다. 순서대로 읽으면 롯데가 끝나지 않아 시간 초과가 난다.
        CountDownLatch megaboxStarted = new CountDownLatch(1);
        given(catalog.lotte()).willAnswer(inv -> {
            if (!megaboxStarted.await(2, TimeUnit.SECONDS)) {
                throw new IllegalStateException("megabox fetch did not start in parallel");
            }
            return List.of(new CinemaMovie("25121", "폭설"));
        });
        given(catalog.megabox()).willAnswer(inv -> {
            megaboxStarted.countDown();
            return List.of(new CinemaMovie("26078700", "폭설"));
        });

        try (CinemaFetchExecutor pool = new CinemaFetchExecutor(2, 4)) {
            BookingLinkService parallel =
                    new BookingLinkService(catalog, tmdbHomeService, pool.executor(), Duration.ofSeconds(3));

            assertThat(parallel.lookup(10L, "폭설", null).links()).extracting(BookingLink::kind)
                    .containsExactly(Kind.MAIN, Kind.DIRECT, Kind.DIRECT, Kind.SEARCH);
        }
    }

    @Test
    void 대기_시간을_넘긴_체인은_이번_요청에서_빈_목록으로_본다() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        given(catalog.lotte()).willAnswer(inv -> {
            release.await(5, TimeUnit.SECONDS);
            return List.of(new CinemaMovie("25121", "폭설"));
        });
        given(catalog.megabox()).willReturn(List.of(new CinemaMovie("26078700", "폭설")));

        try (CinemaFetchExecutor pool = new CinemaFetchExecutor(2, 4)) {
            BookingLinkService bounded =
                    new BookingLinkService(catalog, tmdbHomeService, pool.executor(), Duration.ofMillis(200));

            long start = System.nanoTime();
            List<BookingLink> links = bounded.lookup(10L, "폭설", null).links();
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

            assertThat(elapsedMs).isLessThan(2_000);
            assertThat(links).extracting(BookingLink::kind)
                    .containsExactly(Kind.MAIN, Kind.MAIN, Kind.DIRECT, Kind.SEARCH);
        } finally {
            release.countDown();
        }
    }

    @Test
    void 체인_목록_조회가_예외를_던지면_그_체인만_빈_목록으로_본다() {
        given(catalog.lotte()).willThrow(new IllegalStateException("redis down"));
        given(catalog.megabox()).willReturn(List.of(new CinemaMovie("26078700", "폭설")));

        assertThat(service.lookup(10L, "폭설", null).links()).extracting(BookingLink::kind)
                .containsExactly(Kind.MAIN, Kind.MAIN, Kind.DIRECT, Kind.SEARCH);
    }

    @Test
    void 두_체인_목록을_모두_받으면_complete() {
        given(catalog.lotte()).willReturn(List.of(new CinemaMovie("25121", "폭설")));
        given(catalog.megabox()).willReturn(List.of(new CinemaMovie("26078700", "다른 영화")));

        BookingLinkService.Lookup lookup = service.lookup(10L, "폭설", null);

        assertThat(lookup.complete()).isTrue();
        assertThat(lookup.links()).hasSize(4);
    }

    @Test
    void 한_체인이_예외를_던지면_complete_가_아니다() {
        given(catalog.lotte()).willThrow(new IllegalStateException("redis down"));
        given(catalog.megabox()).willReturn(List.of(new CinemaMovie("26078700", "폭설")));

        BookingLinkService.Lookup lookup = service.lookup(10L, "폭설", null);

        assertThat(lookup.complete()).isFalse();
        assertThat(lookup.links()).extracting(BookingLink::kind)
                .containsExactly(Kind.MAIN, Kind.MAIN, Kind.DIRECT, Kind.SEARCH);
    }

    @Test
    void 한_체인이_빈_목록이면_클라이언트_fallback_으로_보고_complete_가_아니다() {
        given(catalog.lotte()).willReturn(List.of(new CinemaMovie("25121", "폭설")));
        given(catalog.megabox()).willReturn(List.of());

        assertThat(service.lookup(10L, "폭설", null).complete()).isFalse();
    }

    @Test
    void 대기_시간을_넘긴_체인이_있으면_complete_가_아니다() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        given(catalog.lotte()).willAnswer(inv -> {
            release.await(5, TimeUnit.SECONDS);
            return List.of(new CinemaMovie("25121", "폭설"));
        });
        given(catalog.megabox()).willReturn(List.of(new CinemaMovie("26078700", "폭설")));

        try (CinemaFetchExecutor pool = new CinemaFetchExecutor(2, 4)) {
            BookingLinkService bounded =
                    new BookingLinkService(catalog, tmdbHomeService, pool.executor(), Duration.ofMillis(200));

            assertThat(bounded.lookup(10L, "폭설", null).complete()).isFalse();
        } finally {
            release.countDown();
        }
    }
}
