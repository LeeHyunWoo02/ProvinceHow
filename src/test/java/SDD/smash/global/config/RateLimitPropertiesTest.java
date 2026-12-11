package SDD.smash.global.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.support.ResourcePropertySource;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영·개발 설정 파일이 환경변수 없이도 구독 요청 제한 값을 내놓는지 확인한다.
 * 기본값이 빠지면 {@code RATE_LIMIT_SECRET} 이 없는 서버가 기동하지 못한다(SecurityConfig 가 이 값을 읽는다).
 * 환경변수를 섞지 않으려고 파일 하나만 올린다.
 */
class RateLimitPropertiesTest {

    @ParameterizedTest
    @ValueSource(strings = {"application-dev.properties", "application-prod.properties"})
    @DisplayName("환경변수가 하나도 없으면 비밀키는 빈 값, 제한은 24시간에 20회·잠금 1시간이다")
    void resolvesDefaultsWithoutEnvironmentVariables(String file) throws IOException {
        MutablePropertySources sources = new MutablePropertySources();
        sources.addLast(new ResourcePropertySource("classpath:" + file));
        PropertySourcesPropertyResolver properties = new PropertySourcesPropertyResolver(sources);

        assertThat(properties.getProperty("ratelimit.secret")).isEmpty();
        assertThat(properties.getProperty("subscription.rate-limit.window")).isEqualTo("PT24H");
        assertThat(properties.getProperty("subscription.rate-limit.allowed-count")).isEqualTo("20");
        assertThat(properties.getProperty("subscription.rate-limit.lock")).isEqualTo("PT1H");
    }
}
