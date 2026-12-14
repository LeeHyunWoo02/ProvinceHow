package SDD.smash.domain.support.infrastructure.external;

import SDD.smash.global.config.YouthCenterProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * 온통청년(청년정책) API 전용 HTTP 클라이언트 빈.
 *
 * <h2>왜 RestClient 인가</h2>
 * 예전에는 이 어댑터만 WebClient 에 {@code block()} 을 붙여 썼다. 스케줄러 스레드가 결과를 기다리는 구조라
 * 비동기 이점은 없었고, WebClient 고유의 함정만 겪었다 — 기본 버퍼 한도(256KB) 초과로 수집 실패,
 * checkpoint 에 담긴 전체 URL 로 API 키가 로그에 남음, 타임아웃 뒤 늦게 온 오류를 Reactor 가
 * {@code onErrorDropped} 로 직접 찍음. {@code RestClient} 는 본문을 스트림으로 읽어 크기 한도가 없고,
 * 예외 메시지에는 쿼리를 뺀 URL 만 담긴다. 다른 외부 어댑터도 모두 {@code RestClient} 다.
 *
 * <h2>왜 공유 빈을 쓰지 않는가</h2>
 * 공유 {@code restClient}(connect 5s / read 25s)와 달리 이 API 는 읽기 타임아웃을
 * {@code apis.youthcenter.request-timeout-ms}(기본 10초)로 따로 둔다. 1,056회를 순차로 부르므로
 * 응답 없는 호출 하나를 25초씩 기다리면 수집 마감(45분)에 걸린다. 같은 이유로 LOCALDATA 도
 * 전용 빈을 둔다({@code LocalDataHttpClientConfig}). 이 빈의 설정은 support 컨텍스트의
 * 외부 어댑터 하나에만 묶여 있어 그 컨텍스트의 infrastructure 에 둔다(architecture-conventions §3).
 *
 * <h2>타임아웃 의미</h2>
 * WebClient 시절의 {@code request-timeout-ms} 는 요청 전체 시간이었다. 지금은
 * <b>연결 5초 + 읽기 {@code request-timeout-ms}</b>(데이터가 이 시간 동안 하나도 오지 않으면 실패)다.
 *
 * <h2>주입 모호성</h2>
 * 같은 타입 빈이 둘 이상이므로 {@code defaultCandidate = false} 로 등록한다.
 * {@code @Qualifier} 로 이 이름을 지목한 {@code YouthCenterApiAdapter} 에만 주입된다.
 */
@Configuration
public class YouthCenterHttpClientConfig {

    /** 이 빈을 주입받을 때 쓰는 한정자. 어댑터의 {@code @Qualifier} 와 한 쌍이다. */
    public static final String YOUTH_CENTER_REST_CLIENT = "youthCenterRestClient";

    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    /** 설정 실수로 0 이나 너무 작은 값이 들어와도 모든 호출이 즉시 실패하지 않게 하는 하한. */
    static final long MIN_READ_TIMEOUT_MS = 1_000L;

    @Bean(name = YOUTH_CENTER_REST_CLIENT, defaultCandidate = false)
    public RestClient youthCenterRestClient(
            YouthCenterProperties properties,
            @Value("${apis.youthcenter.request-timeout-ms:10000}") long requestTimeoutMs) {

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT);
        factory.setReadTimeout(Duration.ofMillis(Math.max(MIN_READ_TIMEOUT_MS, requestTimeoutMs)));
        return RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .requestFactory(factory)
                .build();
    }
}
