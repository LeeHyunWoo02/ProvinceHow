package SDD.smash.global.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
@EnableConfigurationProperties(YouthCenterProperties.class)
public class YouthCenterConfig {

    /**
     * 온통청년 응답은 정책 100건을 한 번에 받는다. 정책마다 설명문과 대상 우편번호 목록이 길어
     * WebClient 기본 버퍼 한도(256KB)를 넘는 지역이 있다 — 넘으면 {@code DataBufferLimitException} 으로
     * 그 (시군구, 태그) 수집이 통째로 실패한다. 호출은 한 번에 하나씩이라 한도를 넉넉히 둬도
     * 동시에 잡히는 메모리는 응답 하나 분량이다.
     *
     * <p>이 WebClient 는 Boot 가 주입하는 {@code WebClient.Builder} 를 쓰지 않으므로
     * {@code spring.http.codecs.max-in-memory-size} 가 적용되지 않는다. 한도는 여기서만 정한다.
     */
    @Bean
    public WebClient youthCenterWebClient(
            YouthCenterProperties youthCenterProperties,
            @Value("${apis.youthcenter.max-response-size:5MB}") DataSize maxResponseSize)
    {
        int maxInMemoryBytes = Math.toIntExact(maxResponseSize.toBytes());
        return WebClient.builder()
                .baseUrl(youthCenterProperties.getBaseUrl())
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(maxInMemoryBytes))
                .build();
    }
}
