package SDD.smash.domain.support.infrastructure.external;

import SDD.smash.global.config.YouthCenterProperties;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.metrics.ExternalApiMetrics;
import SDD.smash.global.util.RetryBackoff;
import SDD.smash.domain.support.domain.model.SupportPolicy;
import SDD.smash.domain.support.domain.model.SupportPolicyCollection;
import SDD.smash.domain.support.domain.model.SupportPolicyNo;
import SDD.smash.domain.support.domain.model.SupportTag;
import SDD.smash.domain.support.domain.port.SupportPolicyProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * 청년정책(온통청년) API 어댑터. {@code SupportPolicyProvider} 포트 구현이다.
 *
 * <h2>실패를 삼키지 않는다</h2>
 * 예전에는 실패를 빈 응답으로 바꿔 돌려줬고, 그 빈 목록이 정본 저장소에 저장되어
 * <b>일시적인 500 한 번이 그 (시군구, 태그) 의 멀쩡한 정책을 지웠다.</b> 지금은
 * {@link SupportPolicyCollection#notCollected()} 로 "수집하지 못했다"를 알리고
 * 저장 여부는 유스케이스가 판단한다(LOCALDATA 부분 반영 금지와 같은 결이다).
 *
 * <h2>재시도</h2>
 * 지연은 <b>지수 백오프</b>다 — 기본값 기준 1초 → 2초이며 {@code max-retry-after-ms} 가 상한이다.
 * 서버가 {@code Retry-After} 를 명시하면 그 값을 우선한다. 계산식과 설정 이름은
 * {@code infra} 의 {@code LocalDataApiAdapter} 와 맞췄다(컨텍스트가 달라 코드는 공유하지 않는다).
 * 재시도하는 상태는 {@code 429 / 403 / 5xx} 다 — 403 은 이 서버가 호출 과다를 429 대신
 * 403/500 으로 흩뿌리는 실측 패턴 때문에 포함했다. {@code 400/401/404} 는 다시 불러도
 * 같은 결과라 즉시 포기한다.
 *
 * <h2>호출 간격</h2>
 * 264 시군구 × 4 태그 = 1,056회를 쉬지 않고 때리던 것이 403/500 산발의 직접 원인으로 보인다.
 * {@code request-interval-ms} 로 <b>호출 시작 사이의 최소 간격</b>을 강제한다
 * ({@code LocalDataApiAdapter.acquireSlot()} 과 같은 방식이며, 간격 제어를 어댑터에 둔 이유는
 * 외부 서버가 견디는 속도를 아는 쪽이 어댑터이기 때문이다).
 *
 * <h2>비밀값</h2>
 * URL 을 문자열로 조립하지 않고 {@code uriBuilder.queryParam(...)} 에 맡긴다(한글 태그 인코딩).
 * <b>어떤 로그에도 조립된 URL 을 남기지 않는다</b> — {@code apiKeyNm} 이 쿼리에 들어가기 때문이다.
 * 실패 로그에는 예외 객체 대신 {@link #describeFailure(Throwable)} 의 한 줄 요약만 남긴다.
 * {@code RestClient} 예외 메시지는 쿼리를 뺀 URL 만 담아(403·깨진 JSON·읽기 타임아웃·연결 거부로 확인)
 * 지금은 키가 실리지 않는다. 그래도 요약을 고집하는 이유: 클라이언트를 바꾸면 이 성질이 깨질 수 있고
 * (WebClient 시절에는 checkpoint 에 전체 URL 이 실려 실제로 키가 로그에 남았다), 서버가 준 텍스트가
 * 메시지에 섞이므로 키 마스킹·한 줄 정리·길이 제한을 거쳐야 한다.
 *
 * <p>외부 API 어휘({@code zipCd}, {@code plcyKywdNm}, {@code apiKeyNm})는 이 클래스 밖으로 나가지 않는다.
 */
@Component
@Slf4j
public class YouthCenterApiAdapter implements SupportPolicyProvider {

    static final String PARAM_API_KEY = "apiKeyNm";
    static final String PARAM_PAGE_NUM = "pageNum";
    static final String PARAM_PAGE_SIZE = "pageSize";
    static final String PARAM_RETURN_TYPE = "rtnType";
    static final String PARAM_ZIP_CODE = "zipCd";
    static final String PARAM_KEYWORD = "plcyKywdNm";

    private static final int PAGE_NUM = 1;
    private static final int PAGE_SIZE = 100;
    private static final String RETURN_TYPE = "json";

    /** 로그 문자열에 섞인 {@code apiKeyNm=값} 을 찾는다. 값은 다음 {@code &} 나 공백 전까지다. */
    private static final Pattern API_KEY_IN_QUERY = Pattern.compile(PARAM_API_KEY + "=[^&\\s]*");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    /** 실패 요약의 메시지 한 조각 최대 길이. 서버 텍스트가 섞여 무한정 길어지지 않게 한다. */
    private static final int MAX_LOG_TEXT_LENGTH = 300;
    /** 오류 응답 본문을 로그에 남기는 최대 길이. 오류 코드·메시지를 읽기에 충분한 앞부분만 남긴다. */
    private static final int MAX_BODY_SNIPPET_LENGTH = 200;

    private final RestClient restClient;
    private final YouthCenterProperties properties;

    /** 호출 성공/실패 계측. 수집 실패는 기존 데이터를 보존하며 조용히 지나가므로 지표가 필요하다. */
    private final ExternalApiMetrics externalApiMetrics;

    /** 메트릭의 api 태그 값. 수집원 단위다. */
    private static final String API_NAME = "youthcenter";

    private final int maxAttempts;
    private final long retryDelayMs;
    private final double retryBackoffMultiplier;
    private final long maxRetryAfterMs;
    private final long requestIntervalMs;

    private final Object intervalLock = new Object();
    private long nextAllowedAtMillis;

    /**
     * 타임아웃({@code request-timeout-ms})은 여기서 받지 않는다. {@code RestClient} 에서는 요청 팩토리가
     * 정하므로 {@link YouthCenterHttpClientConfig} 가 읽는다.
     */
    public YouthCenterApiAdapter(
            @Qualifier(YouthCenterHttpClientConfig.YOUTH_CENTER_REST_CLIENT) RestClient restClient,
            YouthCenterProperties properties,
            @Value("${apis.youthcenter.max-attempts:3}") int maxAttempts,
            @Value("${apis.youthcenter.retry-delay-ms:1000}") long retryDelayMs,
            @Value("${apis.youthcenter.retry-backoff-multiplier:2}") double retryBackoffMultiplier,
            @Value("${apis.youthcenter.max-retry-after-ms:30000}") long maxRetryAfterMs,
            @Value("${apis.youthcenter.request-interval-ms:1000}") long requestIntervalMs,
            ExternalApiMetrics externalApiMetrics) {

        this.restClient = restClient;
        this.properties = properties;
        this.externalApiMetrics = externalApiMetrics;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.retryDelayMs = Math.max(0, retryDelayMs);
        // 1 미만이면 지연이 줄어들어 백오프가 아니게 된다. 설정 실수를 여기서 흡수한다.
        this.retryBackoffMultiplier = Math.max(1.0d, retryBackoffMultiplier);
        this.maxRetryAfterMs = Math.max(0, maxRetryAfterMs);
        this.requestIntervalMs = Math.max(0, requestIntervalMs);
    }

    // ------------------------------------------------------------------ 포트 구현

    @Override
    public SupportPolicyCollection fetch(SigunguCode code, SupportTag tag) {
        if (apiKey().isEmpty()) {
            // 빈 키로 1,056회를 때려봐야 403 만 받는다. 호출 자체를 하지 않고 수집 실패로 알린다.
            log.warn("[YouthCenter] API 키가 비어 있다(apis.youthcenter.api-key / YOUTH_API_KEY)."
                    + " 호출하지 않는다 sigungu={}, tag={}", code.value(), tag);
            externalApiMetrics.skipped(API_NAME);
            return SupportPolicyCollection.notCollected();
        }

        for (int i = 1; i <= maxAttempts; i++) {
            final int attempt = i;
            if (!acquireSlot()) {
                return SupportPolicyCollection.notCollected();
            }
            try {
                return toCollection(request(code, tag), code, tag);

            } catch (RestClientResponseException e) {
                int status = e.getStatusCode().value();
                if (attempt < maxAttempts && isRetryable(status)) {
                    long wait = RetryBackoff.retryAfterMillis(retryAfterHeader(e))
                            .map(value -> Math.min(value, maxRetryAfterMs))
                            .orElseGet(() -> backoffDelayMs(attempt));
                    log.debug("[YouthCenter] 재시도 sigungu={}, tag={}, status={}, attempt={}/{}, wait={}ms",
                            code.value(), tag, status, attempt, maxAttempts, wait);
                    if (!sleep(wait)) {
                        return SupportPolicyCollection.notCollected();
                    }
                    continue;
                }
                // 403 은 호출 과다와 키 만료(e001 "invalid api key")가 같은 상태로 온다. 본문으로만 구분된다.
                log.warn("[YouthCenter] fetch 실패 sigungu={}, tag={}, status={}, attempts={}, cause={}, body={}"
                        + " — 저장을 건너뛰고 기존 데이터를 보존한다",
                        code.value(), tag, status, attempt, describeStatus(e), responseBodySnippet(e));
                return SupportPolicyCollection.notCollected();

            } catch (RuntimeException e) {
                // 타임아웃·연결 실패(ResourceAccessException)와 응답 해석 실패(RestClientException)가 여기로 온다.
                if (attempt < maxAttempts) {
                    long wait = backoffDelayMs(attempt);
                    log.debug("[YouthCenter] 재시도 sigungu={}, tag={}, attempt={}/{}, wait={}ms, cause={}",
                            code.value(), tag, attempt, maxAttempts, wait, e.getClass().getSimpleName());
                    if (!sleep(wait)) {
                        return SupportPolicyCollection.notCollected();
                    }
                    continue;
                }
                log.warn("[YouthCenter] fetch 실패 sigungu={}, tag={}, attempts={}, cause={}"
                        + " — 저장을 건너뛰고 기존 데이터를 보존한다",
                        code.value(), tag, attempt, describeFailure(e));
                return SupportPolicyCollection.notCollected();
            }
        }
        return SupportPolicyCollection.notCollected();
    }

    // ------------------------------------------------------------------ HTTP

    /**
     * 쿼리 파라미터를 문자열로 붙이지 않는다. 태그는 한글({@code 주거지원} 등)이라
     * 문자열 연결로는 인코딩되지 않은 URL 이 나가 400 의 원인이 된다.
     */
    private YouthCenterApiResponse request(SigunguCode code, SupportTag tag) {
        try {
            YouthCenterApiResponse response = doRequest(code, tag);
            externalApiMetrics.success(API_NAME);
            return response;
        } catch (RuntimeException e) {
            externalApiMetrics.failure(API_NAME);
            throw e;
        }
    }

    private YouthCenterApiResponse doRequest(SigunguCode code, SupportTag tag) {
        return restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path(path())
                        .queryParam(PARAM_API_KEY, apiKey())
                        .queryParam(PARAM_PAGE_NUM, PAGE_NUM)
                        .queryParam(PARAM_PAGE_SIZE, PAGE_SIZE)
                        .queryParam(PARAM_RETURN_TYPE, RETURN_TYPE)
                        .queryParam(PARAM_ZIP_CODE, code.value())
                        .queryParam(PARAM_KEYWORD, tag.getValue())
                        .build())
                // RestClient 는 RestTemplate 과 달리 Accept 를 자동으로 채우지 않는다.
                .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .retrieve()
                .body(YouthCenterApiResponse.class);
    }

    /**
     * 응답을 수집 결과로 옮긴다.
     *
     * <p>{@code result} 나 {@code youthPolicyList} 자체가 없는 응답은 <b>0건이 아니라 수집 실패</b>로
     * 본다(오류 봉투일 가능성이 크다). 정말 0건인 응답은 빈 배열로 온다. 이 구분이 없으면
     * 오류 봉투가 "정책 0건"으로 저장되어 기존 데이터를 지운다.
     */
    private SupportPolicyCollection toCollection(YouthCenterApiResponse response, SigunguCode code, SupportTag tag) {
        if (response == null || response.getResult() == null
                || response.getResult().getYouthPolicyList() == null) {
            log.warn("[YouthCenter] 응답에 정책 목록이 없다 sigungu={}, tag={}, resultCode={}"
                            + " — 저장을 건너뛰고 기존 데이터를 보존한다",
                    code.value(), tag, response == null ? null : response.getResultCode());
            return SupportPolicyCollection.notCollected();
        }
        return SupportPolicyCollection.of(response.getResult().getYouthPolicyList().stream()
                .map(p -> new SupportPolicy(SupportPolicyNo.ofNullable(p.getPlcyNo()).orElse(null),
                        p.getPlcyNm(), p.getAplyUrlAddr(), p.getPlcyKywdNm()))
                .toList());
    }

    // ------------------------------------------------------------------ 호출 제한

    /**
     * 최소 호출 간격을 지킨다. 인터럽트되면 {@code false} 를 돌려주고 호출을 포기한다.
     *
     * <p>간격은 <b>호출 시작 시각</b> 사이로 잰다({@code LocalDataApiAdapter.acquireSlot()} 과 동일).
     */
    private boolean acquireSlot() {
        if (requestIntervalMs <= 0) {
            return true;
        }
        long waitMs;
        synchronized (intervalLock) {
            long now = System.currentTimeMillis();
            waitMs = Math.max(0, nextAllowedAtMillis - now);
            nextAllowedAtMillis = Math.max(now, nextAllowedAtMillis) + requestIntervalMs;
        }
        return sleep(waitMs);
    }

    /**
     * {@code attempt}(1부터)번째 시도가 실패한 뒤 기다릴 시간. 계산은 공용 {@link RetryBackoff} 에 위임한다.
     */
    long backoffDelayMs(int attempt) {
        return RetryBackoff.backoffDelayMs(retryDelayMs, retryBackoffMultiplier, attempt, maxRetryAfterMs);
    }

    /**
     * 재시도할 상태인가.
     *
     * <p>{@code 403} 은 인증 실패가 아니라 호출 과다일 때도 이 서버가 돌려준다(고정된 시군구·태그가
     * 아니라 매번 다른 조합에서 흩어지는 실측 패턴). 키가 정말 잘못됐다면 전 조합이 실패하며
     * 로그로 드러난다. {@code 400/401/404} 는 다시 불러도 같은 결과라 재시도하지 않는다.
     */
    private static boolean isRetryable(int status) {
        return status == 429 || status == 403 || status >= 500;
    }

    /** @return 인터럽트되면 {@code false}. 호출자는 즉시 포기한다. */
    private static boolean sleep(long millis) {
        if (millis <= 0) {
            return true;
        }
        try {
            Thread.sleep(millis);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    // ------------------------------------------------------------------ 보조

    /**
     * 실패 원인을 키 없이 한 줄로 요약한다: {@code 예외 클래스: 메시지 / cause=근본 원인 클래스[: 메시지]}.
     *
     * <p>스택 트레이스는 남기지 않는다(클래스 주석 "비밀값" 참고). 메시지는 {@link #sanitize} 를 거친다.
     * 최상위 메시지가 근본 원인 메시지를 이미 담고 있으면 원인 쪽은 클래스만 남긴다.
     */
    String describeFailure(Throwable e) {
        Throwable root = e;
        // cause 가 서로를 가리키는 순환이어도 멈추도록 깊이를 제한한다.
        for (int depth = 0; depth < 10 && root.getCause() != null && root.getCause() != root; depth++) {
            root = root.getCause();
        }
        String topMessage = e.getMessage();
        String summary = e.getClass().getSimpleName() + ": " + sanitize(topMessage, MAX_LOG_TEXT_LENGTH);
        if (root != e) {
            String rootMessage = root.getMessage();
            summary += " / cause=" + root.getClass().getSimpleName();
            boolean alreadyInTop = rootMessage != null && topMessage != null && topMessage.contains(rootMessage);
            if (rootMessage != null && !alreadyInTop) {
                summary += ": " + sanitize(rootMessage, MAX_LOG_TEXT_LENGTH);
            }
        }
        return summary;
    }

    /**
     * 오류 응답의 상태 요약: {@code 예외 클래스: 상태 코드 상태 문구}.
     *
     * <p>{@code RestClientResponseException} 의 메시지에는 응답 본문이 통째로 들어 있다. 본문은
     * {@link #responseBodySnippet} 이 {@code body=} 로 따로 남기므로 여기서는 상태만 쓴다(같은 본문이
     * 로그 한 줄에 두 번 찍히지 않게).
     */
    String describeStatus(RestClientResponseException e) {
        return e.getClass().getSimpleName() + ": " + e.getStatusCode().value() + " "
                + sanitize(e.getStatusText(), MAX_LOG_TEXT_LENGTH);
    }

    /** 오류 응답 본문 앞부분. 서버가 준 텍스트라 {@link #sanitize} 를 거친다. 본문이 없으면 {@code -}. */
    String responseBodySnippet(RestClientResponseException e) {
        String body = e.getResponseBodyAsString(StandardCharsets.UTF_8);
        return body.isBlank() ? "-" : sanitize(body, MAX_BODY_SNIPPET_LENGTH);
    }

    private static String retryAfterHeader(RestClientResponseException e) {
        HttpHeaders headers = e.getResponseHeaders();
        return headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
    }

    /**
     * 로그에 넣을 외부 텍스트를 정리한다.
     * <ol>
     *   <li>{@code apiKeyNm=값} 과, 형태와 무관하게 설정된 키 값 자체를 가린다.</li>
     *   <li>개행·연속 공백을 공백 하나로 바꿔 로그가 한 줄로 남게 한다.</li>
     *   <li>{@code maxLength} 를 넘으면 자른다 — 가린 <b>뒤에</b> 자르므로 키 일부가 남지 않는다.</li>
     * </ol>
     */
    String sanitize(String text, int maxLength) {
        if (text == null) {
            return null;
        }
        String masked = API_KEY_IN_QUERY.matcher(text).replaceAll(PARAM_API_KEY + "=***");
        String key = apiKey();
        if (!key.isEmpty()) {
            masked = masked.replace(key, "***");
        }
        String oneLine = WHITESPACE.matcher(masked).replaceAll(" ").trim();
        return oneLine.length() <= maxLength ? oneLine : oneLine.substring(0, maxLength) + "…";
    }

    private String path() {
        String value = properties.getPath();
        return value == null ? "" : value.trim();
    }

    private String apiKey() {
        String value = properties.getApiKey();
        return value == null ? "" : value.trim();
    }
}
