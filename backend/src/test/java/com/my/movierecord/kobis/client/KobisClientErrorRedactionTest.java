package com.my.movierecord.kobis.client;

import com.my.movierecord.common.exception.ExternalApiTransientException;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import kr.or.kobis.kobisopenapi.consumer.rest.KobisOpenAPIRestService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * 벤더 JAR 은 HttpURLConnection 으로 호출하므로, HTTP 오류 때 요청 URL(쿼리 포함)을 담은 IOException 을 던진다.
 * KobisClient 가 던지는 예외의 cause 체인에 그 쿼리 값이 남지 않는지 확인한다.
 */
class KobisClientErrorRedactionTest {

    private static final String SECRET = "leak-check-kobis-key-value";
    private static final String VENDOR_URL = "http://kobis.example.test/boxoffice/searchDailyBoxOfficeList.json"
            + "?key=" + SECRET + "&targetDt=20260715&itemPerPage=10";

    private final KobisOpenAPIRestService vendor = mock(KobisOpenAPIRestService.class);
    private final KobisClient client = new KobisClient(vendor);

    @Test
    void HTTP_5xx_벤더_예외의_URL_쿼리는_cause_체인에_남지_않는다() throws Exception {
        given(vendor.getDailyBoxOffice(anyBoolean(), any(), any(), any(), any(), any()))
                .willThrow(new IOException("Server returned HTTP response code: 500 for URL: " + VENDOR_URL));

        assertThatThrownBy(() -> client.fetchDailyBoxOffice("20260715"))
                .isInstanceOf(ExternalApiTransientException.class)
                .satisfies(t -> {
                    assertThat(t.getMessage()).doesNotContain(SECRET);
                    assertThat(t.getCause()).isNotNull();
                    assertThat(t.getCause().toString()).isEqualTo(
                            "java.io.IOException: Server returned HTTP response code: 500 for URL: "
                                    + "http://kobis.example.test/boxoffice/searchDailyBoxOfficeList.json");
                    assertThat(stackTrace(t)).doesNotContain(SECRET).contains("KobisClient");
                });
    }

    @Test
    void HTTP_404_벤더_예외의_URL_쿼리는_cause_체인에_남지_않는다() throws Exception {
        given(vendor.getDailyBoxOffice(anyBoolean(), any(), any(), any(), any(), any()))
                .willThrow(new RuntimeException("wrapped", new FileNotFoundException(VENDOR_URL)));

        assertThatThrownBy(() -> client.fetchDailyBoxOffice("20260715"))
                .isInstanceOf(ExternalApiTransientException.class)
                .satisfies(t -> assertThat(stackTrace(t)).doesNotContain(SECRET).contains("FileNotFoundException"));
    }

    private static String stackTrace(Throwable t) {
        StringWriter out = new StringWriter();
        t.printStackTrace(new PrintWriter(out));
        return out.toString();
    }
}
