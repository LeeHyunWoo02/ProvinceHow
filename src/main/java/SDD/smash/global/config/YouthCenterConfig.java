package SDD.smash.global.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 온통청년 API 설정({@link YouthCenterProperties})을 등록한다.
 *
 * <p>HTTP 클라이언트 빈은 support 컨텍스트의
 * {@code SDD.smash.domain.support.infrastructure.external.YouthCenterHttpClientConfig} 에 있다.
 */
@Configuration
@EnableConfigurationProperties(YouthCenterProperties.class)
public class YouthCenterConfig {
}
