package SDD.smash.domain.support.infrastructure.external;

import SDD.smash.domain.support.domain.model.SupportPolicyCollection;
import SDD.smash.domain.support.domain.model.SupportTag;
import SDD.smash.global.config.YouthCenterProperties;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.metrics.ExternalApiMetrics;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link YouthCenterHttpClientConfig} 가 만든 {@code RestClient} 로 어댑터를 <b>실제 HTTP 로</b> 검증한다.
 *
 * <p>요청 팩토리를 바꿔 끼우는 단위 테스트({@code YouthCenterApiAdapterTest})로는 본문 스트림 읽기,
 * 읽기 타임아웃, 연결 실패가 실제와 같게 재현되지 않는다. 그래서 JDK 내장 {@link HttpServer} 를 띄운다.
 * 실패 경로마다 로그에 API 키가 남지 않는지도 함께 본다.
 */
@ExtendWith(OutputCaptureExtension.class)
class YouthCenterApiAdapterHttpTest {

    private static final String PATH = "/youth-test/getPlcy";
    /** 로그에 절대 나오면 안 되는 값. 다른 문자열과 겹치지 않게 고유하게 둔다. */
    private static final String API_KEY = "secret-key-must-not-leak";
    private static final SigunguCode JONGNO = SigunguCode.of("11110");
    /** WebClient 시절 기본 버퍼 한도. 이보다 큰 응답을 끝까지 읽는지 본다. */
    private static final int WEBCLIENT_DEFAULT_LIMIT_BYTES = 256 * 1024;
    private static final long READ_TIMEOUT_MS = YouthCenterHttpClientConfig.MIN_READ_TIMEOUT_MS;

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("256KB 를 넘는 응답도 끝까지 읽어 수집한다")
    void readsLargeResponse() throws IOException {
        // given
        String body = policies(100, 1_500);
        assertThat(body.getBytes(StandardCharsets.UTF_8).length).isGreaterThan(WEBCLIENT_DEFAULT_LIMIT_BYTES);
        String baseUrl = startServer(json(body));

        // when
        SupportPolicyCollection collection = adapter(baseUrl).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isTrue();
        assertThat(collection.policies()).hasSize(100);
    }

    @Test
    @DisplayName("응답 JSON 이 깨져 있으면 수집 실패로 알리고, 로그에 API 키를 남기지 않는다")
    void doesNotLogApiKeyWhenResponseJsonIsBroken(CapturedOutput output) throws IOException {
        // given: 중간에 잘린 JSON
        String baseUrl = startServer(json("{\"resultCode\":200,\"result\":{\"youthPolicyList\":[{\"plcyNm\":"));

        // when
        SupportPolicyCollection collection = adapter(baseUrl).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isFalse();
        assertThat(output)
                .contains("[YouthCenter] fetch 실패")
                .contains("RestClientException")
                .doesNotContain(API_KEY);
    }

    @Test
    @DisplayName("읽기 타임아웃이 지나도록 응답이 없으면 수집 실패로 알리고, 로그에 API 키를 남기지 않는다")
    void doesNotLogApiKeyWhenReadTimesOut(CapturedOutput output) throws IOException {
        // given: 읽기 타임아웃보다 오래 응답하지 않는 서버
        String baseUrl = startServer(exchange -> {
            try {
                Thread.sleep(READ_TIMEOUT_MS * 2);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });

        // when
        SupportPolicyCollection collection = adapter(baseUrl).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isFalse();
        assertThat(output)
                .contains("[YouthCenter] fetch 실패")
                .contains("ResourceAccessException")
                .doesNotContain(API_KEY);
    }

    @Test
    @DisplayName("연결에 실패하면 수집 실패로 알리고, 로그에 API 키를 남기지 않는다")
    void doesNotLogApiKeyWhenConnectionFails(CapturedOutput output) throws IOException {
        // given: 아무도 듣지 않는 포트
        String baseUrl = "http://127.0.0.1:" + unusedPort();

        // when
        SupportPolicyCollection collection = adapter(baseUrl).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isFalse();
        assertThat(output)
                .contains("[YouthCenter] fetch 실패")
                .contains("ResourceAccessException")
                .doesNotContain(API_KEY);
    }

    // ------------------------------------------------------------------ 보조

    private YouthCenterApiAdapter adapter(String baseUrl) {
        YouthCenterProperties properties = new YouthCenterProperties();
        properties.setBaseUrl(baseUrl);
        properties.setPath(PATH);
        properties.setApiKey(API_KEY);

        RestClient restClient = new YouthCenterHttpClientConfig().youthCenterRestClient(properties, READ_TIMEOUT_MS);
        return new YouthCenterApiAdapter(restClient, properties,
                1, 0L, 2.0d, 0L, 0L,
                new ExternalApiMetrics(new SimpleMeterRegistry()));
    }

    private String startServer(HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(PATH, handler);
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** 고정 본문을 JSON 으로 돌려주는 핸들러. */
    private static HttpHandler json(String body) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        };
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
