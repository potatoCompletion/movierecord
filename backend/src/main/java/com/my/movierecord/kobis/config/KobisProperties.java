package com.my.movierecord.kobis.config;

import com.my.movierecord.common.client.SecretMask;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("kobis.api")
public record KobisProperties(String key) {

    /** 키 값은 로그·오류 메시지에 남지 않게 가린다. */
    @Override
    public String toString() {
        return "KobisProperties[key=" + SecretMask.mask(key) + "]";
    }
}
