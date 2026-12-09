package com.my.movierecord.tmdb.config;

import com.my.movierecord.common.client.SecretMask;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * TMDB REST API 접속 정보. 이미지 CDN 루트({@code tmdb.api.image-base-url})는
 * {@code tmdb.image.TmdbImageUrlProvider} 가 직접 바인딩한다.
 */
@ConfigurationProperties("tmdb.api")
public record TmdbProperties(String baseUrl, String token) {

    /** 토큰 값은 로그·오류 메시지에 남지 않게 가린다. */
    @Override
    public String toString() {
        return "TmdbProperties[baseUrl=" + baseUrl + ", token=" + SecretMask.mask(token) + "]";
    }
}
