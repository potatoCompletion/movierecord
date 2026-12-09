package com.my.movierecord.kobis.client;

import com.my.movierecord.common.exception.ExternalApiTransientException;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import kr.or.kobis.kobisopenapi.consumer.rest.KobisOpenAPIRestService;
import kr.or.kobis.kobisopenapi.consumer.rest.exception.OpenAPIFault;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * 벤더 JAR 은 HttpURLConnection 으로 호출한다. 응답이 오류일 때 벤더가 던지는 예외는 다음과 같다.
 * <ul>
 *   <li>500: 오류 본문을 읽어 {@link OpenAPIFault}(본문의 오류 메시지)</li>
 *   <li>404·410: HttpURLConnection 의 {@link FileNotFoundException}(요청 URL 전체)</li>
 *   <li>그 밖의 4xx·5xx: HttpURLConnection 의 {@link IOException}("Server returned HTTP response code: N for URL: ...")</li>
 * </ul>
 * KobisClient 가 던지는 예외의 메시지·cause·suppressed 어디에도 요청 쿼리 값이 남지 않는지 확인한다.
 */
class KobisClientErrorRedactionTest {

    private static final String SECRET = "leak-check-kobis-key-value";
    private static final String VENDOR_PATH = "http://kobis.example.test/boxoffice/searchDailyBoxOfficeList.json";
    private static final String VENDOR_URL = VENDOR_PATH + "?key=" + SECRET + "&targetDt=20260715&itemPerPage=10";

    private final KobisOpenAPIRestService vendor = mock(KobisOpenAPIRestService.class);
    private final KobisClient client = new KobisClient(vendor);

    @Test
    void HTTP_500_벤더_OpenAPIFault의_본문_메시지를_정리해_남긴다() throws Exception {
        vendorThrows(new OpenAPIFault("요청 처리 중 오류: " + VENDOR_URL));

        Throwable thrown = fetch();

        assertThat(thrown.getCause().getMessage()).isEqualTo(
                "kr.or.kobis.kobisopenapi.consumer.rest.exception.OpenAPIFault: 요청 처리 중 오류: " + VENDOR_PATH);
        assertNoSecret(thrown);
    }

    @Test
    void HTTP_404_FileNotFoundException의_URL_쿼리를_지운다() throws Exception {
        vendorThrows(new FileNotFoundException(VENDOR_URL));

        Throwable thrown = fetch();

        assertThat(thrown.getCause().getMessage()).isEqualTo("java.io.FileNotFoundException: " + VENDOR_PATH);
        assertNoSecret(thrown);
    }

    @Test
    void 그_밖의_HTTP_오류_IOException의_URL_쿼리를_지운다() throws Exception {
        vendorThrows(new IOException("Server returned HTTP response code: 503 for URL: " + VENDOR_URL));

        Throwable thrown = fetch();

        assertThat(thrown.getCause().getMessage()).isEqualTo(
                "java.io.IOException: Server returned HTTP response code: 503 for URL: " + VENDOR_PATH);
        assertThat(stackTrace(thrown)).contains("KobisClient");
        assertNoSecret(thrown);
    }

    @Test
    void suppressed_예외의_URL_쿼리도_지운다() throws Exception {
        IOException failure = new IOException("Server returned HTTP response code: 502 for URL: " + VENDOR_URL);
        failure.addSuppressed(new FileNotFoundException(VENDOR_URL));
        vendorThrows(failure);

        Throwable thrown = fetch();

        assertThat(thrown.getCause().getSuppressed()).hasSize(1);
        assertNoSecret(thrown);
    }

    @Test
    void 순환_cause가_있어도_끝나고_쿼리를_남기지_않는다() throws Exception {
        CyclicIOException a = new CyclicIOException("Server returned HTTP response code: 502 for URL: " + VENDOR_URL);
        CyclicIOException b = new CyclicIOException(VENDOR_URL);
        a.cause = b;
        b.cause = a;
        vendorThrows(a);

        Throwable thrown = fetch();

        assertThat(thrown.getCause().getCause()).isNotNull();
        assertThat(thrown.getCause().getCause().getCause()).isNull();
        assertNoSecret(thrown);
    }

    @Test
    void 깊은_cause_체인은_상한에서_끊고_쿼리를_남기지_않는다() throws Exception {
        Exception chain = new FileNotFoundException(VENDOR_URL);
        for (int i = 0; i < 50; i++) {
            chain = new IOException("wrapped " + i + " " + VENDOR_URL, chain);
        }
        vendorThrows(chain);

        Throwable thrown = fetch();

        assertThat(stackTrace(thrown)).contains("(나머지 cause 생략)");
        assertNoSecret(thrown);
    }

    private void vendorThrows(Exception e) throws Exception {
        given(vendor.getDailyBoxOffice(anyBoolean(), any(), any(), any(), any(), any())).willThrow(e);
    }

    private Throwable fetch() {
        Throwable[] holder = new Throwable[1];
        assertThatThrownBy(() -> client.fetchDailyBoxOffice("20260715"))
                .isInstanceOf(ExternalApiTransientException.class)
                .satisfies(t -> holder[0] = t);
        return holder[0];
    }

    private static void assertNoSecret(Throwable t) {
        assertThat(t.getMessage()).doesNotContain(SECRET);
        assertThat(t.toString()).doesNotContain(SECRET);
        assertThat(stackTrace(t)).doesNotContain(SECRET);
    }

    private static String stackTrace(Throwable t) {
        StringWriter out = new StringWriter();
        t.printStackTrace(new PrintWriter(out));
        return out.toString();
    }

    /** initCause 는 순환을 막으므로, 순환 cause 를 만들려고 getCause 를 바꿔 둔 예외. */
    private static final class CyclicIOException extends IOException {

        private Throwable cause;

        CyclicIOException(String message) {
            super(message);
        }

        @Override
        public synchronized Throwable getCause() {
            return cause;
        }
    }
}
