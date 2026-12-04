package SDD.smash.global.config;

import SDD.smash.global.exception.ErrorCode;
import SDD.smash.global.security.IpHasher;
import SDD.smash.global.security.IpRateLimitFilter;
import SDD.smash.global.security.RateLimitPolicy;
import SDD.smash.global.security.SlidingWindowRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;


@EnableWebSecurity
@Configuration
@RequiredArgsConstructor
public class SecurityConfig {

    private static final String[] SUBSCRIPTION_PATHS = {"/api/subscriptions", "/api/subscriptions/**"};

    /** 요청 제한 대상인 구독 신청 경로(POST). 확정·수신 거부 경로는 대상이 아니다. */
    private static final String SUBSCRIBE_PATH = "/api/subscriptions";
    /** 공통 제한(ApiRateLimitService 의 ip_rate / ip_lock)과 카운터가 섞이지 않게 네임스페이스를 따로 둔다. */
    private static final String SUBSCRIBE_RATE_LIMIT_KEY_PREFIX = "subscription:ratelimit:";

    private final Environment env;

    @Value("${front_url}")
    private String[] frontUrl;

    /** 메일 링크 화면(구독 확정·수신 거부)이 열리는 이 백엔드의 공개 주소. 비어 있을 수 있다. */
    @Value("${subscription.public-base-url:}")
    private String publicBaseUrl;

    @Value("${subscription.rate-limit.window:PT24H}")
    private Duration subscribeRateLimitWindow;

    @Value("${subscription.rate-limit.allowed-count:20}")
    private int subscribeRateLimitAllowedCount;

    @Value("${subscription.rate-limit.lock:PT1H}")
    private Duration subscribeRateLimitLock;

    /** IP 해시용 비밀키. 비어 있으면 IpHasher 가 프로세스 임의 키를 만든다. */
    @Value("${ratelimit.secret:}")
    private String rateLimitSecret;

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, StringRedisTemplate stringRedisTemplate) throws Exception {

        if(isDevProfileActive())
        {
            http
                    .authorizeHttpRequests((auth) -> auth
                            .anyRequest().permitAll()
                    );
        }
        else
        {
            http
                    .authorizeHttpRequests((auth) -> auth
                            .requestMatchers("/api/**").permitAll()
                            // 액추에이터(health/prometheus)를 허용한다. 관리 포트를 따로 뒀어도
                            // 이 필터체인은 관리 포트에도 적용되므로, 허용하지 않으면 Prometheus
                            // 스크랩이 403 으로 막힌다(ActuatorPrometheusIntegrationTest 가 검증).
                            //
                            // EndpointRequest.toAnyEndpoint() 는 쓸 수 없다. 관리 포트를 분리하면
                            // PathMappedEndpoints 빈이 자식(관리) 컨텍스트에만 생겨서, 이 체인이
                            // 사는 메인 컨텍스트에서는 매처가 항상 "무시"로 빠져 403 이 된다.
                            //
                            // 경로를 하나씩 적는다 - 나중에 exposure.include 에 env/beans 를 추가해도
                            // 자동으로 열리지 않게 하려는 의도다. 외부 차단은 compose 가 관리 포트를
                            // publish 하지 않는 것으로 한다.
                            .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/prometheus").permitAll()
                            .anyRequest().authenticated() //기본 거부 정책 적용
                    );
        }

        /**
         * cors 관련 설정
         * */
        http
                .cors((cors) -> cors
                        .configurationSource(new CorsConfigurationSource() {
                            @Override
                            public CorsConfiguration getCorsConfiguration(HttpServletRequest request) {
                                CorsConfiguration config = new CorsConfiguration();

                                List<String> allowed = new ArrayList<>(Arrays.asList(frontUrl));
                                if (isSubscriptionPath(request)) {
                                    // 구독 신청·확정·수신 거부만 POST 를 연다. 확정·수신 거부 버튼은 이 백엔드가
                                    // 내려준 화면에서 눌리므로 자기 자신의 공개 주소도 오리진으로 허용한다.
                                    if (!publicBaseUrl.isBlank()) {
                                        allowed.add(publicBaseUrl.strip().replaceAll("/+$", ""));
                                    }
                                    config.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
                                    // 요청 제한(429)에 걸렸을 때 프론트가 남은 시간을 읽을 수 있게 한다.
                                    config.setExposedHeaders(List.of("Retry-After"));
                                } else {
                                    config.setAllowedMethods(List.of("GET", "OPTIONS")); // GET, OPTIONS(프리플라이트)만 허용
                                }
                                config.setAllowedOrigins(allowed);
                                config.setAllowCredentials(false); // 비회원 + 쿠기 사용 안함
                                config.setAllowedHeaders(List.of("Content-Type", "Accept"));
                                config.setMaxAge(3600L);

                                return config;
                            }
                        }));
        // 구독 API 는 쿠키·세션 인증이 없어(권한은 요청에 실린 토큰뿐) CSRF 로 얻을 것이 없다.
        // 기본 CSRF 보호는 POST 를 403 으로 막으므로 이 경로만 제외한다.
        http
                .csrf((csrf) -> csrf.ignoringRequestMatchers(SUBSCRIPTION_PATHS));

        http
                .formLogin((formLogin) -> formLogin.disable());

        // CorsFilter 뒤에 둔다: 프리플라이트는 CorsFilter 에서 끝나 세지 않고, 429 응답에도 CORS 헤더가 붙어
        // 프론트가 본문의 오류 코드를 읽을 수 있다. 프로파일과 무관하게 항상 건다.
        http
                .addFilterAfter(subscribeRateLimitFilter(stringRedisTemplate), CorsFilter.class);

        return http.build();
    }

    /**
     * 구독 신청(POST /api/subscriptions)만 IP 단위로 제한한다. 호출할 때마다 확인 메일이 나가기 때문이다.
     *
     * <p>{@code @Bean} 으로 두지 않는다. 필터가 빈이면 서블릿 컨테이너가 모든 요청에 한 번 더 건다.
     * 경로는 컨트롤러 매핑과 같은 방식(PathPattern, 디코딩된 경로)으로 비교한다.
     */
    private IpRateLimitFilter subscribeRateLimitFilter(StringRedisTemplate stringRedisTemplate) {
        RateLimitPolicy policy = new RateLimitPolicy(
                subscribeRateLimitWindow, subscribeRateLimitAllowedCount, subscribeRateLimitLock);

        return new IpRateLimitFilter(
                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, SUBSCRIBE_PATH),
                new SlidingWindowRateLimiter(
                        stringRedisTemplate, SUBSCRIBE_RATE_LIMIT_KEY_PREFIX, policy, Clock.systemUTC()),
                IpHasher.of(rateLimitSecret),
                ErrorCode.SUBSCRIPTION_RATE_LIMITED,
                "구독 신청이 너무 많습니다. 잠시 후 다시 시도해 주세요.");
    }

    private boolean isSubscriptionPath(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path != null && (path.equals("/api/subscriptions") || path.startsWith("/api/subscriptions/"));
    }

    private boolean isDevProfileActive() {
        return Arrays.stream(env.getActiveProfiles())
                .anyMatch(p -> p.equalsIgnoreCase("dev"));
    }
}
