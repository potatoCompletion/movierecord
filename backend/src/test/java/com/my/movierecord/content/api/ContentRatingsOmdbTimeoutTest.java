package com.my.movierecord.content.api;

import com.my.movierecord.omdb.client.OmdbClient;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 응답하지 않는 OMDb 를 흉내 낸 로컬 소켓(연결은 받고 아무것도 보내지 않음)에 실제 {@code OmdbConfig} 클라이언트와 resilience4j 프록시를
 * 그대로 붙여, 외부 평점 API 와 상세 본문 API 가 어떻게 응답하는지 본다. 외부로 나가지 않는다. TMDB 만 목이다.
 *
 * <ul>
 *   <li>외부 평점: 읽기 타임아웃(2s)에서 끊겨 200 + 빈 목록. 타임아웃은 다시 시도하지 않으므로 OMDb 연결은 한 번이다.</li>
 *   <li>서킷이 열려 있으면 OMDb 에 연결하지 않고 바로 200 + 빈 목록.</li>
 *   <li>상세 본문: OMDb 에 연결하지 않고 바로 응답한다.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ContentRatingsOmdbTimeoutTest {

    /** 읽기 타임아웃 2s 에 연결 시간·느린 CI 여유를 더한 상한. 타임아웃을 다시 시도하면(2s × 2) 넘는다. */
    private static final Duration RATINGS_UPPER_BOUND = Duration.ofMillis(3_800);
    /** OMDb 를 기다리지 않는 응답의 상한. 읽기 타임아웃(2s)보다 짧다. */
    private static final Duration NO_WAIT_UPPER_BOUND = Duration.ofMillis(1_500);

    private static final SilentServer OMDB = new SilentServer();

    @DynamicPropertySource
    static void omdbBaseUrl(DynamicPropertyRegistry registry) {
        registry.add("omdb.api.base-url", OMDB::baseUrl);
    }

    @AfterAll
    static void closeServer() {
        OMDB.close();
    }

    @Autowired
    MockMvc mockMvc;

    @Autowired
    CircuitBreakerRegistry circuitBreakerRegistry;

    @MockitoBean
    TmdbClient tmdbClient;

    @BeforeEach
    void reset() {
        circuitBreakerRegistry.circuitBreaker(OmdbClient.INSTANCE).reset();
        OMDB.resetConnections();
    }

    private static TmdbMovieDetail movie(long id) {
        return new TmdbMovieDetail(id, "인셉션", "Inception", "", "꿈속의 꿈", null, null, null, null, "2010-07-15",
                148, List.of(), 8.369, 37000, "en", List.of(), "tt1375666");
    }

    @Test
    void 외부_평점_OMDb_가_응답하지_않으면_읽기_타임아웃에서_끊겨_200_빈_목록() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));

        long start = System.nanoTime();
        mockMvc.perform(get("/api/movies/27205/ratings"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$", hasSize(0)));
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(elapsed).isLessThan(RATINGS_UPPER_BOUND);
        // 즉시 실패가 아니라 실제로 OMDb 응답을 기다리다 끊겼는지 함께 본다.
        assertThat(elapsed).isGreaterThan(Duration.ofMillis(1_500));
        assertThat(OMDB.connections()).isEqualTo(1);
        // 타임아웃은 서킷에 실패로 집계돼 반복 장애 때 서킷이 열린다.
        assertThat(circuitBreakerRegistry.circuitBreaker(OmdbClient.INSTANCE).getMetrics().getNumberOfFailedCalls())
                .isEqualTo(1);
    }

    @Test
    void 외부_평점_서킷이_열려_있으면_OMDb_에_연결하지_않고_바로_200_빈_목록() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));
        circuitBreakerRegistry.circuitBreaker(OmdbClient.INSTANCE).transitionToOpenState();

        long start = System.nanoTime();
        mockMvc.perform(get("/api/movies/27205/ratings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(elapsed).isLessThan(NO_WAIT_UPPER_BOUND);
        assertThat(OMDB.connections()).isZero();
    }

    @Test
    void 상세_본문은_OMDb_가_응답하지_않아도_기다리지_않는다() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));

        long start = System.nanoTime();
        mockMvc.perform(get("/api/movies/27205"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.movie.title").value("인셉션"))
                .andExpect(jsonPath("$.ratings", hasSize(1)))
                .andExpect(jsonPath("$.ratings[0].source").value("TMDB"));
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(elapsed).isLessThan(NO_WAIT_UPPER_BOUND);
        assertThat(OMDB.connections()).isZero();
    }

    /** 연결을 받아 세기만 하고 아무것도 보내지 않는 루프백 서버. 받은 소켓은 닫지 않고 들고 있어 클라이언트가 응답을 기다리게 한다. */
    private static final class SilentServer implements AutoCloseable {

        private final ServerSocket socket;
        private final AtomicInteger connections = new AtomicInteger();
        private final List<Socket> accepted = new ArrayList<>();

        SilentServer() {
            try {
                socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            Thread acceptor = new Thread(this::acceptLoop, "silent-omdb");
            acceptor.setDaemon(true);
            acceptor.start();
        }

        private void acceptLoop() {
            while (!socket.isClosed()) {
                try {
                    Socket client = socket.accept();
                    synchronized (accepted) {
                        accepted.add(client);
                    }
                    connections.incrementAndGet();
                } catch (IOException e) {
                    return;
                }
            }
        }

        String baseUrl() {
            InetAddress address = socket.getInetAddress();
            String host = address.getHostAddress().contains(":")
                    ? "[" + address.getHostAddress() + "]" : address.getHostAddress();
            return "http://" + host + ":" + socket.getLocalPort();
        }

        int connections() {
            return connections.get();
        }

        void resetConnections() {
            connections.set(0);
        }

        @Override
        public void close() {
            try {
                socket.close();
                synchronized (accepted) {
                    for (Socket client : accepted) {
                        client.close();
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
