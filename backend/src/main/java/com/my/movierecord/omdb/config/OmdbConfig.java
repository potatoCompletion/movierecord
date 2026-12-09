package com.my.movierecord.omdb.config;

import com.my.movierecord.common.client.ExternalApiErrorHandler;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(OmdbProperties.class)
public class OmdbConfig {

    // 평점 배지는 부가 정보라 상세 화면을 오래 붙잡지 않도록 다른 API(3s/5s)보다 짧게 둔다.
    // 타임아웃은 재시도하지 않으므로(application.properties 의 omdbApi retry) 최악 대기는 이 값 1회다.
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(1);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(2);

    @Bean
    public RestClient omdbRestClient(OmdbProperties props) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT);
        factory.setReadTimeout(READ_TIMEOUT);
        return RestClient.builder()
                .baseUrl(props.baseUrl())
                .requestFactory(factory)
                .defaultStatusHandler(HttpStatusCode::isError, ExternalApiErrorHandler.forApi("omdb"))
                .build();
    }
}
