package com.my.movierecord.common.client;

import com.my.movierecord.kobis.config.KobisProperties;
import com.my.movierecord.omdb.config.OmdbProperties;
import com.my.movierecord.tmdb.config.TmdbProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SecretPropertiesToStringTest {

    private static final String SECRET = "leak-check-secret-value";

    @Test
    void 외부_API_설정의_toString은_키와_토큰을_가린다() {
        assertThat(new OmdbProperties("https://omdb.example.test", SECRET).toString())
                .isEqualTo("OmdbProperties[baseUrl=https://omdb.example.test, key=****]");
        assertThat(new KobisProperties(SECRET).toString())
                .isEqualTo("KobisProperties[key=****]");
        assertThat(new TmdbProperties("https://tmdb.example.test", SECRET).toString())
                .isEqualTo("TmdbProperties[baseUrl=https://tmdb.example.test, token=****]");
    }

    @Test
    void 값이_없으면_없다는_사실만_보인다() {
        assertThat(SecretMask.mask(null)).isEqualTo("null");
        assertThat(SecretMask.mask("")).isEqualTo("(empty)");
        assertThat(new KobisProperties(null).toString()).isEqualTo("KobisProperties[key=null]");
    }

    @Test
    void record의_값_비교는_그대로다() {
        assertThat(new OmdbProperties("u", SECRET)).isEqualTo(new OmdbProperties("u", SECRET));
        assertThat(new OmdbProperties("u", SECRET).key()).isEqualTo(SECRET);
    }
}
