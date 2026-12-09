package com.my.movierecord.common.client;

import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.common.exception.ExternalApiTransientException;
import com.my.movierecord.omdb.client.OmdbClient;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 쿼리 문자열에 요청 값을 담는 외부 API 호출이 실패할 때, 예외 메시지·toString·스택트레이스·로그 어디에도
 * 쿼리 값이 남지 않는지 실제 HTTP 서버와 실제 RestClient 설정으로 확인한다.
 */
@SpringBootTest(properties = "omdb.api.key=" + ExternalApiQueryRedactionTest.SECRET)
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class ExternalApiQueryRedactionTest {

    static final String SECRET = "leak-check-omdb-key-value";

    private static final AtomicInteger STATUS = new AtomicInteger(200);
    private static final AtomicLong DELAY_MILLIS = new AtomicLong(0);
    private static final HttpServer SERVER = startServer();

    @Autowired
    OmdbClient omdbClient;

    @Autowired
    CircuitBreakerRegistry circuitBreakerRegistry;

    @DynamicPropertySource
    static void omdbBaseUrl(DynamicPropertyRegistry registry) {
        registry.add("omdb.api.base-url", ExternalApiQueryRedactionTest::baseUrl);
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
    }

    @BeforeEach
    void reset() {
        STATUS.set(200);
        DELAY_MILLIS.set(0);
        circuitBreakerRegistry.circuitBreaker("omdbApi").reset();
    }

    @Test
    void JDK_HTTP_클라이언트_로거는_DEBUG를_찍지_않는다() {
        org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger("sun.net.www.protocol.http.HttpURLConnection");

        assertThat(logger.isInfoEnabled()).isTrue();
        assertThat(logger.isDebugEnabled()).isFalse();
        // JUL 쪽에서도 FINE(요청 줄·헤더)을 만들지 않아야 한다.
        assertThat(java.util.logging.Logger.getLogger("sun.net.www.protocol.http.HttpURLConnection")
                .isLoggable(java.util.logging.Level.FINE)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 404, 429, 500, 503})
    void OMDb_HTTP_오류는_fallback_로그에_쿼리_값을_남기지_않는다(int status, CapturedOutput output) {
        STATUS.set(status);

        assertThat(omdbClient.getRatings("tt0000001")).isEmpty();

        assertThat(output.getAll())
                .contains("OMDB ratings fetch failed for tt0000001")
                .containsPattern("omdb API returned HTTP " + status + " for GET " + baseUrl() + "\\R")
                .doesNotContain(SECRET);
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 429, 500})
    void HTTP_오류_예외의_메시지_toString_스택트레이스에_쿼리_값이_없다(int status) {
        STATUS.set(status);
        RestClient client = productionLikeClient(Duration.ofSeconds(5));

        assertThatThrownBy(() -> getWithSecretQuery(client))
                .isInstanceOfAny(ExternalApiClientException.class, ExternalApiTransientException.class)
                .satisfies(t -> assertNoSecret(t));
    }

    @Test
    void 읽기_타임아웃_예외의_메시지_toString_스택트레이스에_쿼리_값이_없다() {
        DELAY_MILLIS.set(1_000);
        RestClient client = productionLikeClient(Duration.ofMillis(200));

        assertThatThrownBy(() -> getWithSecretQuery(client))
                .isInstanceOf(ResourceAccessException.class)
                .hasRootCauseInstanceOf(SocketTimeoutException.class)
                .satisfies(t -> assertNoSecret(t));
    }

    @Test
    void 연결_실패_예외의_메시지_toString_스택트레이스에_쿼리_값이_없다() throws IOException {
        int closedPort;
        try (var socket = new java.net.ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        RestClient client = RestClient.builder()
                .baseUrl("http://127.0.0.1:" + closedPort)
                .requestFactory(requestFactory(Duration.ofMillis(500)))
                .defaultStatusHandler(HttpStatusCode::isError, ExternalApiErrorHandler.forApi("omdb"))
                .build();

        assertThatThrownBy(() -> getWithSecretQuery(client))
                .isInstanceOf(ResourceAccessException.class)
                .satisfies(t -> assertNoSecret(t));
    }

    /** OmdbConfig 와 같은 구성(SimpleClientHttpRequestFactory + ExternalApiErrorHandler). 타임아웃만 짧게 둔다. */
    private static RestClient productionLikeClient(Duration readTimeout) {
        return RestClient.builder()
                .baseUrl(baseUrl())
                .requestFactory(requestFactory(readTimeout))
                .defaultStatusHandler(HttpStatusCode::isError, ExternalApiErrorHandler.forApi("omdb"))
                .build();
    }

    private static SimpleClientHttpRequestFactory requestFactory(Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(500));
        factory.setReadTimeout(readTimeout);
        return factory;
    }

    private static Map<String, Object> getWithSecretQuery(RestClient client) {
        return client.get()
                .uri(b -> b.path("/").queryParam("i", "tt0000001").queryParam("apikey", SECRET).build())
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    private static void assertNoSecret(Throwable t) {
        assertThat(t.getMessage()).doesNotContain(SECRET);
        assertThat(t.toString()).doesNotContain(SECRET);
        assertThat(UrlQueryRedactorTest.stackTrace(t)).doesNotContain(SECRET);
    }

    private static String baseUrl() {
        return "http://127.0.0.1:" + SERVER.getAddress().getPort();
    }

    private static HttpServer startServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                try (exchange) {
                    long delay = DELAY_MILLIS.get();
                    if (delay > 0) {
                        Thread.sleep(delay);
                    }
                    byte[] body = "{\"Response\":\"False\"}".getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(STATUS.get(), body.length);
                    exchange.getResponseBody().write(body);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (IOException ignored) {
                    // 클라이언트가 타임아웃으로 먼저 끊은 경우
                }
            });
            server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException("테스트 HTTP 서버를 띄우지 못했다", e);
        }
    }
}
