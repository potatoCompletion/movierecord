package com.my.movierecord.booking.config;

import com.my.movierecord.common.client.ExternalApiErrorHandler;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(CinemaProperties.class)
public class CinemaClientConfig {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);
    // 체인 2곳 × 동시 캐시 미스 2건. 캐시 미스 때만 쓰이므로 작게 둔다.
    private static final int FETCH_THREADS = 4;
    private static final int FETCH_QUEUE_CAPACITY = 16;

    @Bean
    public RestClient lotteCinemaRestClient(CinemaProperties props) {
        return build(props.lotteBaseUrl(), "lotteCinema");
    }

    @Bean
    public RestClient megaboxRestClient(CinemaProperties props) {
        return build(props.megaboxBaseUrl(), "megabox");
    }

    @Bean
    public CinemaFetchExecutor cinemaFetchExecutor() {
        return new CinemaFetchExecutor(FETCH_THREADS, FETCH_QUEUE_CAPACITY);
    }

    private static RestClient build(String baseUrl, String apiName) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT);
        factory.setReadTimeout(READ_TIMEOUT);
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultStatusHandler(HttpStatusCode::isError, ExternalApiErrorHandler.forApi(apiName))
                .build();
    }
}
