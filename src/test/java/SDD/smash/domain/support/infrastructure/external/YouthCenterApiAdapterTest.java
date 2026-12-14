package SDD.smash.domain.support.infrastructure.external;

import SDD.smash.domain.support.domain.model.SupportPolicyCollection;
import SDD.smash.domain.support.domain.model.SupportPolicyNo;
import SDD.smash.domain.support.domain.model.SupportTag;
import SDD.smash.global.config.YouthCenterProperties;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.metrics.ExternalApiMetrics;
import SDD.smash.global.util.RetryBackoff;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 외부 API 를 호출하지 않는다. {@code ClientHttpRequestFactory} 를 바꿔 끼워 응답을 합성한다
 * ({@code spring-test} 의 {@code MockClientHttpRequest/Response}). 실제 HTTP 로 확인할 동작
 * (큰 응답, 깨진 본문, 읽기 타임아웃, 연결 실패)은 {@code YouthCenterApiAdapterHttpTest} 에서 본다.
 */
@ExtendWith(OutputCaptureExtension.class)
class YouthCenterApiAdapterTest {

    private static final String BASE_URL = "http://localhost";
    private static final String PATH = "/youth-test/getPlcy";
    private static final String API_KEY = "test-api-key";
    private static final SigunguCode JONGNO = SigunguCode.of("11110");

    private static final String TWO_POLICIES = """
            {"resultCode":200,"resultMessage":"성공","result":{"youthPolicyList":[
              {"plcyNo":"20250101005400110001","plcyNm":"청년월세지원","aplyUrlAddr":"https://example.test/a","plcyKywdNm":"주거지원"},
              {"plcyNm":"청년전세보증","aplyUrlAddr":"https://example.test/b","plcyKywdNm":"주거지원"}
            ]}}
            """;
    private static final String NO_POLICY = """
            {"resultCode":200,"resultMessage":"성공","result":{"youthPolicyList":[]}}
            """;
    private static final String ERROR_ENVELOPE = """
            {"resultCode":500,"resultMessage":"서버 오류"}
            """;

    private final List<URI> requestedUris = new ArrayList<>();
    private final Deque<Supplier<ClientHttpResponse>> responses = new ArrayDeque<>();
    private RestClient restClient;
    private YouthCenterProperties properties;

    @BeforeEach
    void setUp() {
        ClientHttpRequestFactory requestFactory = (uri, method) -> {
            requestedUris.add(uri);
            Supplier<ClientHttpResponse> next = responses.poll();
            if (next == null) {
                throw new AssertionError("예상보다 많이 호출됐다");
            }
            MockClientHttpRequest request = new MockClientHttpRequest(method, uri);
            request.setResponse(next.get());
            return request;
        };
        restClient = RestClient.builder().baseUrl(BASE_URL).requestFactory(requestFactory).build();

        properties = new YouthCenterProperties();
        properties.setBaseUrl(BASE_URL);
        properties.setPath(PATH);
        properties.setApiKey(API_KEY);
    }

    /** 간격·지연을 0 으로 둬 테스트가 느려지지 않게 한다. 지연 계산 자체는 순수 함수로 따로 검증한다. */
    private YouthCenterApiAdapter adapter(int maxAttempts) {
        return adapter(maxAttempts, 0L);
    }

    private YouthCenterApiAdapter adapter(int maxAttempts, long requestIntervalMs) {
        return new YouthCenterApiAdapter(restClient, properties,
                maxAttempts, 0L, 2.0d, 30_000L, requestIntervalMs,
                new ExternalApiMetrics(new SimpleMeterRegistry()));
    }

    private void enqueue(HttpStatus status, String body) {
        responses.add(() -> {
            MockClientHttpResponse response =
                    new MockClientHttpResponse(body.getBytes(StandardCharsets.UTF_8), status);
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
            return response;
        });
    }

    private void enqueueStatus(HttpStatus status) {
        responses.add(() -> new MockClientHttpResponse(new byte[0], status));
    }

    // ------------------------------------------------------------------ URL 조립

    @Test
    @DisplayName("한글 태그가 퍼센트 인코딩된 쿼리로 나간다")
    void encodesKoreanTagInQueryString() {
        // given
        enqueue(HttpStatus.OK, TWO_POLICIES);

        // when
        adapter(1).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        URI uri = requestedUris.get(0);
        String encodedTag = URLEncoder.encode(SupportTag.HOUSING_SUPPORT.getValue(), StandardCharsets.UTF_8);
        assertThat(uri.getPath()).isEqualTo(PATH);
        assertThat(uri.getRawQuery()).contains("plcyKywdNm=" + encodedTag);
        assertThat(uri.getRawQuery()).doesNotContain(SupportTag.HOUSING_SUPPORT.getValue());
        assertThat(uri.getQuery())
                .contains("plcyKywdNm=" + SupportTag.HOUSING_SUPPORT.getValue())
                .contains("zipCd=" + JONGNO.value())
                .contains("apiKeyNm=" + API_KEY)
                .contains("rtnType=json");
    }

    // ------------------------------------------------------------------ 실패 / 0건

    @Test
    @DisplayName("수집에 실패하면 빈 목록이 아니라 '수집하지 못함'을 돌려준다")
    void reportsNotCollectedWhenServerFails() {
        // given
        enqueueStatus(HttpStatus.INTERNAL_SERVER_ERROR);

        // when
        SupportPolicyCollection collection = adapter(1).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isFalse();
        assertThat(collection.policies()).isEmpty();
    }

    @Test
    @DisplayName("정책 목록이 빈 배열이면 정말 0건을 수집한 것이다")
    void reportsCollectedWhenPolicyListIsEmpty() {
        // given
        enqueue(HttpStatus.OK, NO_POLICY);

        // when
        SupportPolicyCollection collection = adapter(1).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isTrue();
        assertThat(collection.size()).isZero();
    }

    @Test
    @DisplayName("정책 목록 자체가 없는 오류 봉투는 0건이 아니라 수집 실패다")
    void reportsNotCollectedWhenPolicyListIsAbsent() {
        // given
        enqueue(HttpStatus.OK, ERROR_ENVELOPE);

        // when
        SupportPolicyCollection collection = adapter(1).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isFalse();
    }

    @Test
    @DisplayName("수집에 성공하면 외부 어휘를 도메인 정책으로 옮긴다")
    void mapsResponseToDomainPolicies() {
        // given
        enqueue(HttpStatus.OK, TWO_POLICIES);

        // when
        SupportPolicyCollection collection = adapter(1).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isTrue();
        assertThat(collection.policies()).hasSize(2);
        assertThat(collection.policies().get(0).name()).isEqualTo("청년월세지원");
        assertThat(collection.policies().get(0).applyUrl()).isEqualTo("https://example.test/a");
        assertThat(collection.policies().get(0).keyword()).isEqualTo("주거지원");
        assertThat(collection.policies().get(0).policyNo()).isEqualTo(SupportPolicyNo.of("20250101005400110001"));
        // 번호가 없는 정책은 번호 없이 담긴다(새 정책 판별에서만 빠진다)
        assertThat(collection.policies().get(1).policyNo()).isNull();
    }

    @Test
    @DisplayName("API 키가 비어 있으면 호출하지 않고 수집 실패로 알린다")
    void doesNotCallWhenApiKeyIsBlank() {
        // given
        properties.setApiKey("  ");

        // when
        SupportPolicyCollection collection = adapter(3).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isFalse();
        assertThat(requestedUris).isEmpty();
    }

    // ------------------------------------------------------------------ 재시도

    @Test
    @DisplayName("500 은 재시도하고 마지막 시도가 성공하면 수집에 성공한다")
    void retriesServerErrorAndSucceedsOnLastAttempt() {
        // given
        enqueueStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        enqueueStatus(HttpStatus.SERVICE_UNAVAILABLE);
        enqueue(HttpStatus.OK, TWO_POLICIES);

        // when
        SupportPolicyCollection collection = adapter(3).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isTrue();
        assertThat(requestedUris).hasSize(3);
    }

    @Test
    @DisplayName("403 은 호출 과다 신호로 보고 재시도한다")
    void retriesForbidden() {
        // given
        enqueueStatus(HttpStatus.FORBIDDEN);
        enqueue(HttpStatus.OK, NO_POLICY);

        // when
        SupportPolicyCollection collection = adapter(3).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isTrue();
        assertThat(requestedUris).hasSize(2);
    }

    @Test
    @DisplayName("400 은 다시 불러도 같은 결과라 재시도하지 않는다")
    void doesNotRetryBadRequest() {
        // given
        enqueueStatus(HttpStatus.BAD_REQUEST);

        // when
        SupportPolicyCollection collection = adapter(3).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isFalse();
        assertThat(requestedUris).hasSize(1);
    }

    @Test
    @DisplayName("404 도 재시도하지 않는다")
    void doesNotRetryNotFound() {
        // given
        enqueueStatus(HttpStatus.NOT_FOUND);

        // when
        adapter(3).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(requestedUris).hasSize(1);
    }

    @Test
    @DisplayName("재시도를 다 써도 실패하면 시도 횟수만큼만 호출하고 포기한다")
    void givesUpAfterMaxAttempts() {
        // given
        enqueueStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        enqueueStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        enqueueStatus(HttpStatus.INTERNAL_SERVER_ERROR);

        // when
        SupportPolicyCollection collection = adapter(3).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isFalse();
        assertThat(requestedUris).hasSize(3);
    }

    // ------------------------------------------------------------------ 지연 계산

    @Test
    @DisplayName("재시도 지연이 지수적으로 늘어나고 상한에서 멈춘다")
    void growsRetryDelayExponentiallyUpToCap() {
        assertThat(RetryBackoff.backoffDelayMs(1_000L, 2.0d, 1, 30_000L)).isEqualTo(1_000L);
        assertThat(RetryBackoff.backoffDelayMs(1_000L, 2.0d, 2, 30_000L)).isEqualTo(2_000L);
        assertThat(RetryBackoff.backoffDelayMs(1_000L, 2.0d, 3, 30_000L)).isEqualTo(4_000L);
        assertThat(RetryBackoff.backoffDelayMs(1_000L, 2.0d, 10, 30_000L)).isEqualTo(30_000L);
    }

    @Test
    @DisplayName("배수가 1 미만이어도 지연이 줄어들지 않는다")
    void neverShrinksRetryDelay() {
        assertThat(RetryBackoff.backoffDelayMs(1_000L, 0.5d, 3, 30_000L)).isEqualTo(1_000L);
    }

    @Test
    @DisplayName("서버가 준 Retry-After 초를 밀리초로 읽는다")
    void readsRetryAfterHeaderAsSeconds() {
        // given
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.RETRY_AFTER, "3");

        // then
        assertThat(RetryBackoff.retryAfterMillis(headers.getFirst(HttpHeaders.RETRY_AFTER))).contains(3_000L);
        assertThat(RetryBackoff.retryAfterMillis(new HttpHeaders().getFirst(HttpHeaders.RETRY_AFTER)))
                .isEqualTo(Optional.empty());
    }

    // ------------------------------------------------------------------ 호출 간격

    @Test
    @DisplayName("연속 호출 사이에 최소 간격을 둔다")
    void keepsMinimumIntervalBetweenCalls() {
        // given
        long intervalMs = 200L;
        enqueue(HttpStatus.OK, NO_POLICY);
        enqueue(HttpStatus.OK, NO_POLICY);
        YouthCenterApiAdapter adapter = adapter(1, intervalMs);

        // when
        long startedAt = System.currentTimeMillis();
        adapter.fetch(JONGNO, SupportTag.HOUSING_SUPPORT);
        adapter.fetch(JONGNO, SupportTag.INTERN);
        long elapsed = System.currentTimeMillis() - startedAt;

        // then — 첫 호출은 즉시, 두 번째 호출이 간격만큼 기다린다
        assertThat(elapsed).isGreaterThanOrEqualTo(intervalMs);
        assertThat(requestedUris).hasSize(2);
    }

    // ------------------------------------------------------------------ 비밀값

    @Test
    @DisplayName("실패 요약에서 쿼리 형태의 키와, 형태와 무관한 키 값 자체를 모두 가린다")
    void masksApiKeyInFailureSummary() {
        // given
        RuntimeException e = new RuntimeException(
                "Body from GET http://localhost/getPlcy?apiKeyNm=" + API_KEY + "&pageNum=1",
                new IllegalStateException("key was " + API_KEY));

        // when
        String summary = adapter(1).describeFailure(e);

        // then
        assertThat(summary)
                .doesNotContain(API_KEY)
                .contains("RuntimeException: Body from GET http://localhost/getPlcy?apiKeyNm=***&pageNum=1")
                .contains("cause=IllegalStateException: key was ***");
    }

    @Test
    @DisplayName("실패 요약은 개행 없이 한 줄이고, 지나치게 긴 메시지는 자른다")
    void keepsFailureSummaryOnOneBoundedLine() {
        // given
        RuntimeException e = new RuntimeException("첫 줄\n둘째 줄\r\n" + "가".repeat(1_000));

        // when
        String summary = adapter(1).describeFailure(e);

        // then
        assertThat(summary)
                .doesNotContain("\n").doesNotContain("\r")
                .startsWith("RuntimeException: 첫 줄 둘째 줄 ")
                .endsWith("…");
        assertThat(summary.length()).isLessThan(400);
    }

    @Test
    @DisplayName("최상위 메시지가 원인 메시지를 이미 담고 있으면 원인은 클래스만 남긴다")
    void doesNotRepeatCauseMessageAlreadyInTopMessage() {
        // given
        RuntimeException e = new RuntimeException(
                "200 OK from GET http://localhost/getPlcy, but response failed with cause: limit exceeded",
                new IllegalStateException("limit exceeded"));

        // when
        String summary = adapter(1).describeFailure(e);

        // then
        assertThat(summary).endsWith(" / cause=IllegalStateException");
    }

    @Test
    @DisplayName("최종 실패한 오류 응답의 본문 앞부분을 로그에 남긴다 — 403 의 키 만료(e001)를 구분하기 위해")
    void logsErrorResponseBodyOnFinalFailure(CapturedOutput output) {
        // given
        enqueue(HttpStatus.FORBIDDEN, "{\"errorCode\":\"e001\",\n\"errorMsg\":\"invalid api key.\"}");

        // when
        SupportPolicyCollection collection = adapter(1).fetch(JONGNO, SupportTag.HOUSING_SUPPORT);

        // then
        assertThat(collection.collected()).isFalse();
        assertThat(output)
                .contains("status=403")
                .contains("body={\"errorCode\":\"e001\", \"errorMsg\":\"invalid api key.\"}")
                .doesNotContain(API_KEY);
    }
}
