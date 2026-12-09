package com.my.movierecord.omdb.config;

import com.my.movierecord.common.client.SecretMask;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("omdb.api")
public record OmdbProperties(String baseUrl, String key) {

    /** 키 값은 로그·오류 메시지에 남지 않게 가린다. */
    @Override
    public String toString() {
        return "OmdbProperties[baseUrl=" + baseUrl + ", key=" + SecretMask.mask(key) + "]";
    }
}
