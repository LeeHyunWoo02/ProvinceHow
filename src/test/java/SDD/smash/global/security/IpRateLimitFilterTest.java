package SDD.smash.global.security;

import SDD.smash.global.exception.ErrorCode;
import SDD.smash.global.security.SlidingWindowRateLimiter.Decision;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class IpRateLimitFilterTest {

    private static final String CLIENT_IP = "198.51.100.23";
    private static final String MESSAGE = "구독 신청이 너무 많습니다. 잠시 후 다시 시도해 주세요.";
    private static final Decision ALLOWED = new Decision(true, Duration.ZERO, false);

    @Mock
    private SlidingWindowRateLimiter rateLimiter;

    private final IpHasher ipHasher = IpHasher.of("filter-test-secret");
    private IpRateLimitFilter filter;

    @BeforeEach
    void setUp() {
        filter = filterWith(rateLimiter);
    }

    @Test
    @DisplayName("한도 안이면 다음 필터로 넘기고, 제한 단위로는 IP 원문이 아니라 해시를 쓴다")
    void passesAllowedRequestUsingHashedIp() throws Exception {
        given(rateLimiter.tryAcquire(anyString())).willReturn(ALLOWED);
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(subscribe(), response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getStatus()).isEqualTo(200);
        ArgumentCaptor<String> subject = ArgumentCaptor.forClass(String.class);
        then(rateLimiter).should().tryAcquire(subject.capture());
        assertThat(subject.getValue()).isEqualTo(ipHasher.hash(CLIENT_IP)).doesNotContain(CLIENT_IP);
    }

    @Test
    @DisplayName("한도를 넘으면 429 + Retry-After + API 오류 형식 본문을 돌려주고 뒤로 넘기지 않는다")
    void rejectsWithTooManyRequests() throws Exception {
        given(rateLimiter.tryAcquire(anyString())).willReturn(new Decision(false, Duration.ofMillis(3_599_001), true));
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(subscribe(), response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader("Retry-After")).isEqualTo("3600");
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getContentAsString(StandardCharsets.UTF_8))
                .isEqualTo("{\"code\":\"SUBSCRIPTION_RATE_LIMITED\",\"message\":\"" + MESSAGE + "\"}");
    }

    @Test
    @DisplayName("확정·수신 거부 경로, 조회 API, OPTIONS 는 세지 않고 그대로 넘긴다")
    void skipsEverythingButTheTarget() throws Exception {
        MockHttpServletRequest[] others = {
                request("OPTIONS", "/api/subscriptions"),
                request("GET", "/api/subscriptions"),
                request("GET", "/api/subscriptions/confirm"),
                request("POST", "/api/subscriptions/confirm"),
                request("GET", "/api/subscriptions/unsubscribe"),
                request("POST", "/api/subscriptions/unsubscribe"),
                request("GET", "/api/detail"),
                request("GET", "/api/recommend"),
        };

        for (MockHttpServletRequest other : others) {
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(other, new MockHttpServletResponse(), chain);
            assertThat(chain.getRequest()).as("%s %s", other.getMethod(), other.getRequestURI()).isNotNull();
        }

        then(rateLimiter).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("퍼센트 인코딩으로 경로를 바꿔 써도 대상에서 빠지지 않는다")
    void matchesPercentEncodedPath() throws Exception {
        given(rateLimiter.tryAcquire(anyString())).willReturn(new Decision(false, Duration.ofHours(1), false));
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request("POST", "/api/%73ubscriptions"), response, chain);

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    @DisplayName("제한 확인이 예외로 실패하면 막지 않고 통과시키며 WARN 을 남긴다")
    void failsOpenWhenLimiterThrows(CapturedOutput output) throws Exception {
        given(rateLimiter.tryAcquire(anyString())).willThrow(new RedisConnectionFailureException("Unable to connect to Redis"));
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(subscribe(), response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(output.getOut()).contains("WARN").contains("[ratelimit] 요청 제한 확인 실패").doesNotContain(CLIENT_IP);
    }

    @Test
    @DisplayName("Redis 에 실제로 연결할 수 없을 때도 요청은 통과한다")
    void failsOpenWhenRedisIsUnreachable() throws Exception {
        LettuceConnectionFactory broken = UnreachableRedis.connectionFactory();
        try {
            RateLimitPolicy policy = new RateLimitPolicy(Duration.ofHours(24), 20, Duration.ofHours(1));
            IpRateLimitFilter unreachable = filterWith(new SlidingWindowRateLimiter(
                    new StringRedisTemplate(broken), "subscription:ratelimit:", policy, Clock.systemUTC()));
            MockFilterChain chain = new MockFilterChain();
            MockHttpServletResponse response = new MockHttpServletResponse();

            unreachable.doFilter(subscribe(), response, chain);

            assertThat(chain.getRequest()).isNotNull();
            assertThat(response.getStatus()).isEqualTo(200);
        } finally {
            broken.destroy();
        }
    }

    @Test
    @DisplayName("잠금 로그에는 해시 앞부분만 남고 IP 원문은 남지 않는다")
    void logsLockWithoutRawIp(CapturedOutput output) throws Exception {
        given(rateLimiter.tryAcquire(anyString())).willReturn(new Decision(false, Duration.ofHours(1), true));

        filter.doFilter(subscribe(), new MockHttpServletResponse(), new MockFilterChain());

        assertThat(output.getOut())
                .contains("[ratelimit] 한도 초과로 잠금")
                .contains(ipHasher.hash(CLIENT_IP).substring(0, 12))
                .doesNotContain(ipHasher.hash(CLIENT_IP))
                .doesNotContain(CLIENT_IP);
    }

    @Test
    @DisplayName("이미 잠긴 대상의 반복 요청은 로그를 남기지 않는다")
    void doesNotLogRepeatedRejections(CapturedOutput output) throws Exception {
        given(rateLimiter.tryAcquire(anyString())).willReturn(new Decision(false, Duration.ofHours(1), false));

        filter.doFilter(subscribe(), new MockHttpServletResponse(), new MockFilterChain());

        assertThat(output.getOut()).doesNotContain("[ratelimit] 한도 초과로 잠금");
    }

    private IpRateLimitFilter filterWith(SlidingWindowRateLimiter limiter) {
        return new IpRateLimitFilter(
                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/subscriptions"),
                limiter, ipHasher, ErrorCode.SUBSCRIPTION_RATE_LIMITED, MESSAGE);
    }

    private MockHttpServletRequest subscribe() {
        return request("POST", "/api/subscriptions");
    }

    private MockHttpServletRequest request(String method, String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setRemoteAddr(CLIENT_IP);
        return request;
    }
}
