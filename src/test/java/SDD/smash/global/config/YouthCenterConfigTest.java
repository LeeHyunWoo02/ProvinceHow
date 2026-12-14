package SDD.smash.global.config;

import SDD.smash.domain.support.domain.model.SupportPolicyCollection;
import SDD.smash.domain.support.domain.model.SupportTag;
import SDD.smash.domain.support.infrastructure.external.YouthCenterApiAdapter;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.metrics.ExternalApiMetrics;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.util.unit.DataSize;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link YouthCenterConfig} 가 만든 WebClient 를 <b>실제 HTTP 로</b> 검증한다.
 *
 * <p>{@code ExchangeFunction} 으로 응답을 합성하면 응답 본문 디코딩이 테스트가 만든 기본 전략(256KB)을
 * 타서 설정한 버퍼 한도가 검증되지 않는다. 그래서 JDK 내장 {@link HttpServer} 를 띄운다
 * (새 테스트 의존성 없음).
 */
@ExtendWith(OutputCaptureExtension.class)
class YouthCenterConfigTest {

    private static final String PATH = "/youth-test/getPlcy";
    /** 로그에 절대 나오면 안 되는 값. 다른 문자열과 겹치지 않게 고유하게 둔다. */
    private static final String API_KEY = "secret-key-must-not-leak";
    private static final SigunguCode JONGNO = SigunguCode.of("11110");
    private static final int WEBCLIENT_DEFAULT_LIMIT_BYTES = 256 * 1024;

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("기본 버퍼 한도(256KB)보다 큰 응답도 끝까지 읽어 수집한다")
    void readsResponseLargerThanDefaultBuffer() throws IOException {
        // given
        String body = policies(100, 1_500);
        assertThat(body.getBytes(StandardCharsets.UTF_8).length).isGreaterThan(WEBCLIENT_DEFAULT_LIMIT_BYTES);
        String baseUrl = startServer(body);

        // when
        SupportPolicyCollection collection = adapter(baseUrl, DataSize.ofMegabytes(5))
                .fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isTrue();
        assertThat(collection.policies()).hasSize(100);
    }

    @Test
    @DisplayName("응답이 설정한 한도를 넘으면 수집 실패로 알리고, 로그에 API 키를 남기지 않는다")
    void doesNotLogApiKeyWhenResponseExceedsLimit(CapturedOutput output) throws IOException {
        // given
        String baseUrl = startServer(policies(10, 1_500));

        // when
        SupportPolicyCollection collection = adapter(baseUrl, DataSize.ofKilobytes(1))
                .fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isFalse();
        assertThat(output)
                .contains("[YouthCenter] fetch 실패")
                .contains("DataBufferLimitException")
                .doesNotContain(API_KEY);
    }

    @Test
    @DisplayName("응답 JSON 이 깨져 있으면 수집 실패로 알리고, 로그에 API 키를 남기지 않는다")
    void doesNotLogApiKeyWhenResponseJsonIsBroken(CapturedOutput output) throws IOException {
        // given: 중간에 잘린 JSON. 디코딩 예외의 checkpoint 에 키가 든 전체 URL 이 실린다.
        String baseUrl = startServer("{\"resultCode\":200,\"result\":{\"youthPolicyList\":[{\"plcyNm\":");

        // when
        SupportPolicyCollection collection = adapter(baseUrl, DataSize.ofMegabytes(5))
                .fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isFalse();
        assertThat(output)
                .contains("[YouthCenter] fetch 실패")
                .contains("DecodingException")
                .doesNotContain(API_KEY);
    }

    @Test
    @DisplayName("연결에 실패해도 로그에 API 키를 남기지 않는다")
    void doesNotLogApiKeyWhenConnectionFails(CapturedOutput output) throws IOException {
        // given: 아무도 듣지 않는 포트
        String baseUrl = "http://127.0.0.1:" + unusedPort();

        // when
        SupportPolicyCollection collection = adapter(baseUrl, DataSize.ofMegabytes(5))
                .fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isFalse();
        assertThat(output)
                .contains("[YouthCenter] fetch 실패")
                .doesNotContain(API_KEY);
    }

    // ------------------------------------------------------------------ 보조

    private YouthCenterApiAdapter adapter(String baseUrl, DataSize maxResponseSize) {
        YouthCenterProperties properties = new YouthCenterProperties();
        properties.setBaseUrl(baseUrl);
        properties.setPath(PATH);
        properties.setApiKey(API_KEY);

        WebClient webClient = new YouthCenterConfig().youthCenterWebClient(properties, maxResponseSize);
        return new YouthCenterApiAdapter(webClient, properties,
                5_000L, 1, 0L, 2.0d, 0L, 0L,
                new ExternalApiMetrics(new SimpleMeterRegistry()));
    }

    private String startServer(String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(PATH, exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static int unusedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    /** 실제 응답처럼 정책마다 긴 설명문이 붙은 JSON. 한글이라 글자당 3바이트다. */
    private static String policies(int count, int descriptionLength) {
        String description = "가".repeat(descriptionLength);
        StringBuilder json = new StringBuilder(
                "{\"resultCode\":200,\"resultMessage\":\"성공\",\"result\":{\"youthPolicyList\":[");
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"plcyNo\":\"P-").append(i)
                    .append("\",\"plcyNm\":\"정책").append(i)
                    .append("\",\"aplyUrlAddr\":\"https://example.test/").append(i)
                    .append("\",\"plcyKywdNm\":\"주거지원\",\"plcyExplnCn\":\"").append(description)
                    .append("\"}");
        }
        return json.append("]}}").toString();
    }
}
