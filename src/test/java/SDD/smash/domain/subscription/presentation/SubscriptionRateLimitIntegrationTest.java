package SDD.smash.domain.subscription.presentation;

import SDD.smash.IntegrationTestSupport;
import SDD.smash.RedisTestContainer;
import SDD.smash.domain.address.application.AddressQueryService;
import SDD.smash.domain.address.application.dto.RegionCodeView;
import SDD.smash.domain.subscription.domain.port.SubscriptionMailSender;
import SDD.smash.global.domain.model.SidoCode;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.security.IpRateLimitFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.filter.ForwardedHeaderFilter;

import javax.sql.DataSource;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.times;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 구독 신청의 IP 단위 요청 제한을 실제 보안 필터체인·MySQL·<b>Redis</b> 로 확인한다(한도는 3으로 낮췄다).
 * 운영처럼 {@code server.forward-headers-strategy=framework} 를 켜고, 비밀키는 비워 둔다.
 * 프록시(Caddy)는 루프백에서 연결해 {@code X-Forwarded-For} 로 클라이언트 주소를 넘기는 것으로 흉내 낸다.
 * <b>Docker 데몬이 떠 있어야 한다.</b>
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "subscription.token-secret=integration-test-secret-0123456789abcdef",
        "subscription.public-base-url=https://api.example.test",
        "subscription.rate-limit.window=PT24H",
        "subscription.rate-limit.allowed-count=3",
        "subscription.rate-limit.lock=PT1H",
        "ratelimit.secret=",
        "server.forward-headers-strategy=framework",
        // 통합 테스트 컨텍스트는 저마다 풀 2개(기본 10개씩)를 쥔 채 캐시돼 MySQL 기본 한도(151)에 닿아 있다.
        // 이 컨텍스트는 풀을 작게 잡고 끝나면 닫아(@DirtiesContext) 다른 테스트의 몫을 줄이지 않는다.
        "spring.datasource-data.maximum-pool-size=3",
        "spring.datasource-meta.maximum-pool-size=3"
})
@DirtiesContext
class SubscriptionRateLimitIntegrationTest extends IntegrationTestSupport {

    private static final String FRONT_ORIGIN = "http://localhost:5173";
    private static final String CLIENT = "198.51.100.23";
    private static final String OTHER_CLIENT = "198.51.100.24";
    private static final int LIMIT = 3;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private Environment environment;

    @Autowired
    @Qualifier("dataDBSource")
    private DataSource dataSource;

    @MockitoBean
    private SubscriptionMailSender subscriptionMailSender;

    /** 시군구 시드가 없는 테스트 DB 라 존재 검증과 지역 이름만 대체한다. */
    @MockitoBean
    private AddressQueryService addressQueryService;

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", RedisTestContainer::host);
        registry.add("spring.data.redis.port", RedisTestContainer::port);
    }

    @BeforeEach
    void setUp() {
        RedisTestContainer.flush(redis);
        jdbc().update("DELETE FROM region_subscription");
        given(addressQueryService.getRegionCode(any())).willReturn(Optional.of(
                new RegionCodeView(SidoCode.of("47"), "경상북도", SigunguCode.of("47170"), "안동시")));
    }

    @Test
    @DisplayName("한도까지는 통과하고, 넘으면 429 + Retry-After + SUBSCRIPTION_RATE_LIMITED 이며 메일도 저장도 없다")
    void answers429OverLimitWithoutMailOrStorage() throws Exception {
        for (int i = 0; i < LIMIT; i++) {
            subscribe("user" + i + "@example.com", CLIENT).andExpect(status().isAccepted());
        }

        MvcResult blocked = subscribe("blocked@example.com", CLIENT)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_RATE_LIMITED"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                // 프론트가 본문의 오류 코드를 읽을 수 있도록 CORS 헤더가 붙는다
                .andExpect(header().string("Access-Control-Allow-Origin", FRONT_ORIGIN))
                .andExpect(header().string("Access-Control-Expose-Headers", "Retry-After"))
                .andReturn();

        // 윈도우(24시간)가 다시 비는 시각이 최소 잠금(1시간)보다 늦으므로 그때까지 기다리라고 알린다
        long retryAfter = Long.parseLong(blocked.getResponse().getHeader("Retry-After"));
        assertThat(retryAfter).isBetween(86_000L, 86_400L);
        then(subscriptionMailSender).should(times(LIMIT)).sendConfirmation(any());
        assertThat(emails()).hasSize(LIMIT).doesNotContain("blocked@example.com");
    }

    @Test
    @DisplayName("한 IP 가 막혀도 다른 IP 는 영향받지 않는다")
    void doesNotAffectOtherClients() throws Exception {
        exhaust(CLIENT);

        subscribe("other@example.com", OTHER_CLIENT).andExpect(status().isAccepted());
    }

    @Test
    @DisplayName("막힌 IP 라도 확정·수신 거부 경로와 조회 API 는 제한받지 않고, 그 요청들은 세지 않는다")
    void leavesLinkAndQueryApisAlone() throws Exception {
        exhaust(CLIENT);
        List<String> keysBefore = redisKeys();

        List<MockHttpServletRequestBuilder> others = List.of(
                get("/api/subscriptions/confirm").param("token", "no-such-token"),
                post("/api/subscriptions/confirm").param("token", "no-such-token"),
                get("/api/subscriptions/unsubscribe").param("token", "no-such-token"),
                post("/api/subscriptions/unsubscribe").param("token", "no-such-token"),
                get("/api/detail"),
                get("/api/recommend"));
        for (MockHttpServletRequestBuilder other : others) {
            int status = mockMvc.perform(other.header("X-Forwarded-For", CLIENT)).andReturn().getResponse().getStatus();
            assertThat(status).isNotEqualTo(429);
        }

        // 처음 보는 IP 가 그 경로들만 부를 때도 키가 생기지 않는다
        mockMvc.perform(get("/api/subscriptions/confirm").param("token", "x").header("X-Forwarded-For", OTHER_CLIENT));
        mockMvc.perform(get("/api/detail").header("X-Forwarded-For", OTHER_CLIENT));
        assertThat(redisKeys()).containsExactlyInAnyOrderElementsOf(keysBefore);
    }

    @Test
    @DisplayName("프리플라이트(OPTIONS)는 세지 않는다")
    void doesNotCountPreflight() throws Exception {
        for (int i = 0; i < LIMIT * 3; i++) {
            mockMvc.perform(options("/api/subscriptions")
                            .header("X-Forwarded-For", CLIENT)
                            .header("Origin", FRONT_ORIGIN)
                            .header("Access-Control-Request-Method", "POST")
                            .header("Access-Control-Request-Headers", "content-type"))
                    .andExpect(status().isOk());
        }
        assertThat(redisKeys()).isEmpty();

        for (int i = 0; i < LIMIT; i++) {
            subscribe("user" + i + "@example.com", CLIENT).andExpect(status().isAccepted());
        }
    }

    @Test
    @DisplayName("X-Forwarded-For 앞쪽 값이나 Forwarded 헤더를 바꿔 가며 보내도 같은 IP 로 센다")
    void cannotBypassWithForgedForwardedHeaders() throws Exception {
        // 이 테스트가 의미 있으려면 remoteAddr 을 헤더 값으로 바꾸는 ForwardedHeaderFilter 가 켜져 있어야 한다
        assertThat(context.getBeansOfType(FilterRegistrationBean.class).values())
                .anyMatch(registration -> registration.getFilter() instanceof ForwardedHeaderFilter);

        for (int i = 0; i < LIMIT; i++) {
            forged("user" + i + "@example.com", i).andExpect(status().isAccepted());
        }

        for (int i = LIMIT; i < LIMIT + 5; i++) {
            forged("user" + i + "@example.com", i)
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value("SUBSCRIPTION_RATE_LIMITED"));
        }
        then(subscriptionMailSender).should(times(LIMIT)).sendConfirmation(any());
    }

    @Test
    @DisplayName("프록시를 거치지 않고 공인 주소가 직접 연결하면 X-Forwarded-For 를 무시하고 연결 주소로 센다")
    void countsByPeerAddressWhenConnectedDirectly() throws Exception {
        for (int i = 0; i < LIMIT; i++) {
            direct("user" + i + "@example.com", "10.1.1." + i).andExpect(status().isAccepted());
        }

        direct("blocked@example.com", "10.1.1.99").andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("경로를 퍼센트 인코딩으로 바꿔 써도 제한을 피하지 못한다")
    void cannotBypassWithEncodedPath() throws Exception {
        // 인코딩된 경로도 컨트롤러에 닿는다(202). 그래서 필터도 디코딩된 경로로 맞추고, 이 요청도 센다.
        for (int i = 0; i < LIMIT; i++) {
            encodedPath("encoded" + i + "@example.com").andExpect(status().isAccepted());
        }

        encodedPath("blocked@example.com").andExpect(status().isTooManyRequests());
        subscribe("blocked@example.com", CLIENT).andExpect(status().isTooManyRequests());
        assertThat(emails()).hasSize(LIMIT).doesNotContain("blocked@example.com");
    }

    /** 브라우저가 아닌 클라이언트(Origin 없음)가 경로의 s 를 %73 으로 바꿔 보낸다. */
    private ResultActions encodedPath(String email) throws Exception {
        return mockMvc.perform(post(URI.create("/api/%73ubscriptions"))
                .header("X-Forwarded-For", CLIENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(email)));
    }

    @Test
    @DisplayName("검증에 실패한 신청도 한 번으로 센다")
    void countsInvalidRequestsToo() throws Exception {
        for (int i = 0; i < LIMIT; i++) {
            subscribe("not-an-email", CLIENT).andExpect(status().isBadRequest());
        }

        subscribe("user@example.com", CLIENT).andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("여러 지역을 담은 신청도 지역 수와 상관없이 요청 1건으로 센다")
    void countsMultiRegionRequestOnce() throws Exception {
        for (int i = 0; i < LIMIT; i++) {
            mockMvc.perform(post("/api/subscriptions")
                            .header("Origin", FRONT_ORIGIN)
                            .header("X-Forwarded-For", CLIENT)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"user" + i + "@example.com\","
                                    + "\"sigunguCodes\":[\"47170\",\"46150\",\"52110\"],\"privacyConsent\":true}"))
                    .andExpect(status().isAccepted());
        }

        subscribe("blocked@example.com", CLIENT).andExpect(status().isTooManyRequests());
        // 요청마다 확인 메일은 한 통이고 행은 지역마다 생긴다
        then(subscriptionMailSender).should(times(LIMIT)).sendConfirmation(any());
        assertThat(emails()).hasSize(LIMIT * 3);
    }

    @Test
    @DisplayName("Redis 에는 구독 전용 네임스페이스의 해시 키만 남고 IP 원문은 남지 않는다")
    void storesOnlyHashedKeysInOwnNamespace() throws Exception {
        exhaust(CLIENT);

        assertThat(redisKeys())
                .hasSize(2)
                .allMatch(key -> key.matches("subscription:ratelimit:(window|lock):[0-9a-f]{64}"))
                .noneMatch(key -> key.contains(CLIENT));
        assertThat(redis.opsForZSet().range(windowKey(), 0, -1)).noneMatch(member -> member.contains(CLIENT));
    }

    @Test
    @DisplayName("비밀키 없이 떴고, 필터는 빈이 아니라 보안 필터체인에 한 번만 들어 있다")
    void runsWithoutSecretAndIsRegisteredOnce() {
        assertThat(environment.getProperty("ratelimit.secret")).isEmpty();

        // 빈이면 서블릿 컨테이너가 모든 요청에 한 번 더 건다
        assertThat(context.getBeanNamesForType(IpRateLimitFilter.class)).isEmpty();
        assertThat(context.getBean(FilterChainProxy.class).getFilterChains())
                .allSatisfy(chain -> assertThat(chain.getFilters())
                        .filteredOn(IpRateLimitFilter.class::isInstance).hasSize(1));
    }

    /** {@code client} 의 한도를 다 쓰고 한 번 더 보내 잠근다. */
    private void exhaust(String client) throws Exception {
        for (int i = 0; i < LIMIT; i++) {
            subscribe("user" + i + "@example.com", client).andExpect(status().isAccepted());
        }
        subscribe("over@example.com", client).andExpect(status().isTooManyRequests());
    }

    /** Caddy 를 거친 요청: 루프백에서 연결하고 X-Forwarded-For 에 클라이언트 주소가 온다. */
    private ResultActions subscribe(String email, String client) throws Exception {
        return mockMvc.perform(post("/api/subscriptions")
                .header("Origin", FRONT_ORIGIN)
                .header("X-Forwarded-For", client)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(email)));
    }

    /** 프록시가 값을 덧붙이는 구성에서 클라이언트가 매번 다른 위조 값을 실어 보내는 경우 */
    private ResultActions forged(String email, int seed) throws Exception {
        return mockMvc.perform(post("/api/subscriptions")
                .header("Origin", FRONT_ORIGIN)
                .header("Forwarded", "for=203.0.113." + seed)
                .header("X-Forwarded-For", "203.0.114." + seed + ", " + CLIENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(email)));
    }

    /** 프록시 없이 공인 주소에서 직접 들어온 요청 */
    private ResultActions direct(String email, String forgedForwardedFor) throws Exception {
        return mockMvc.perform(post("/api/subscriptions")
                .with(request -> {
                    request.setRemoteAddr("203.0.113.50");
                    return request;
                })
                .header("Origin", FRONT_ORIGIN)
                .header("X-Forwarded-For", forgedForwardedFor)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(email)));
    }

    private String body(String email) {
        return "{\"email\":\"" + email + "\",\"sigunguCode\":\"47170\",\"privacyConsent\":true}";
    }

    private List<String> emails() {
        return jdbc().queryForList("SELECT email FROM region_subscription", String.class);
    }

    private List<String> redisKeys() {
        List<String> keys = new ArrayList<>();
        try (Cursor<String> cursor = redis.scan(ScanOptions.scanOptions().match("*").count(100).build())) {
            cursor.forEachRemaining(keys::add);
        }
        return keys;
    }

    private String windowKey() {
        return redisKeys().stream().filter(key -> key.contains(":window:")).findFirst().orElseThrow();
    }

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }
}
