package com.my.movierecord.booking.client;

import com.my.movierecord.booking.dto.CinemaMovie;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** 체인 내부 API 응답(실제 응답에서 필드만 줄인 형태)을 예매 가능 영화 목록으로 바꾸는지 검증한다. */
class CinemaClientParsingTest {

    @Test
    void 롯데는_상영작과_개봉예정작을_합치고_예매가능한_영화만_중복없이_남긴다() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://lotte.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String playing = """
                {"Movies":{"Items":[
                  {"RepresentationMovieCode":"25121","MovieNameKR":"폭설","BookingYN":"Y"},
                  {"RepresentationMovieCode":"AD","MovieNameKR":"AD","BookingYN":null},
                  {"RepresentationMovieCode":"20710","MovieNameKR":"듄: 파트2","BookingYN":"Y"}]}}""";
        String upcoming = """
                {"Movies":{"Items":[
                  {"RepresentationMovieCode":"20710","MovieNameKR":"듄: 파트2","BookingYN":"Y"},
                  {"RepresentationMovieCode":"25999","MovieNameKR":"예매 전 영화","BookingYN":"N"},
                  {"RepresentationMovieCode":"25259","MovieNameKR":"유 캔 씨 에브리씽","BookingYN":"Y"}]}}""";
        server.expect(requestTo("http://lotte.test/LCWS/Movie/MovieData.aspx"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("moviePlayYN%22%3A%22Y")))
                .andRespond(withSuccess(playing, MediaType.TEXT_HTML));
        server.expect(requestTo("http://lotte.test/LCWS/Movie/MovieData.aspx"))
                .andExpect(content().string(containsString("moviePlayYN%22%3A%22N")))
                .andRespond(withSuccess(upcoming, MediaType.TEXT_HTML));

        List<CinemaMovie> movies = new LotteCinemaClient(builder.build(), JsonMapper.builder().build())
                .getBookableMovies();

        assertThat(movies).containsExactly(
                new CinemaMovie("25121", "폭설"),
                new CinemaMovie("20710", "듄: 파트2"),
                new CinemaMovie("25259", "유 캔 씨 에브리씽"));
        server.verify();
    }

    @Test
    void 메가박스는_예매가능한_영화만_남긴다() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://megabox.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String body = """
                {"totCnt":3,"movieList":[
                  {"rpstMovieNo":"26078700","movieNm":"어벤져스: 둠스데이","bokdAbleYn":"Y"},
                  {"rpstMovieNo":"26000000","movieNm":"예매 종료","bokdAbleYn":"N"},
                  {"rpstMovieNo":null,"movieNm":"번호 없음","bokdAbleYn":"Y"}]}""";
        server.expect(requestTo("http://megabox.test/on/oh/oha/Movie/selectMovieList.do"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        List<CinemaMovie> movies = new MegaboxClient(builder.build()).getBookableMovies();

        assertThat(movies).containsExactly(new CinemaMovie("26078700", "어벤져스: 둠스데이"));
        server.verify();
    }

    @Test
    void 메가박스_movieList가_없거나_본문이_비면_구조_오류로_예외를_던진다() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://megabox.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://megabox.test/on/oh/oha/Movie/selectMovieList.do"))
                .andRespond(withSuccess("{\"msg\":\"점검 중\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://megabox.test/on/oh/oha/Movie/selectMovieList.do"))
                .andRespond(withSuccess());
        MegaboxClient client = new MegaboxClient(builder.build());

        assertThatThrownBy(client::getBookableMovies)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("unexpected Megabox response shape");
        assertThatThrownBy(client::getBookableMovies)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("unexpected Megabox response shape");
        server.verify();
    }

    @Test
    void 롯데_Movies_Items가_없거나_본문이_비면_구조_오류로_예외를_던진다() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://lotte.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://lotte.test/LCWS/Movie/MovieData.aspx"))
                .andRespond(withSuccess("{\"Movies\":{}}", MediaType.TEXT_HTML));
        server.expect(requestTo("http://lotte.test/LCWS/Movie/MovieData.aspx"))
                .andRespond(withSuccess());
        LotteCinemaClient client = new LotteCinemaClient(builder.build(), JsonMapper.builder().build());

        assertThatThrownBy(client::getBookableMovies)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("unexpected Lotte Cinema response shape");
        assertThatThrownBy(client::getBookableMovies)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("unexpected Lotte Cinema response shape");
        server.verify();
    }

    @Test
    void 목록이_비어_있는_정상_응답은_오류가_아니다() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://megabox.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://megabox.test/on/oh/oha/Movie/selectMovieList.do"))
                .andRespond(withSuccess("{\"totCnt\":0,\"movieList\":[]}", MediaType.APPLICATION_JSON));

        assertThat(new MegaboxClient(builder.build()).getBookableMovies()).isEmpty();
        server.verify();
    }
}
