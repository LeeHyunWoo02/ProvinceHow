package SDD.smash.global.security;

import SDD.smash.RedisTestContainer;
import SDD.smash.global.security.SlidingWindowRateLimiter.Decision;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Lua 스크립트의 윈도우·잠금 동작을 <b>실제 Redis 7</b>(Testcontainers)로 확인한다. Docker 데몬이 떠 있어야 한다.
 * 시간은 스크립트가 호출자의 시계만 보므로 가짜 시계를 돌려 24시간짜리 윈도우를 그대로 검증한다.
 */
class SlidingWindowRateLimiterTest {

    private static final String PREFIX = "subscription:ratelimit:";
    private static final RateLimitPolicy DEFAULT_POLICY =
            new RateLimitPolicy(Duration.ofHours(24), 20, Duration.ofHours(1));
    private static final String SUBJECT = "a1b2c3";

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redis;

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-04T00:00:00Z"));

    @BeforeAll
    static void connect() {
        connectionFactory = RedisTestContainer.newConnectionFactory();
        redis = new StringRedisTemplate(connectionFactory);
    }

    @AfterAll
    static void disconnect() {
        connectionFactory.destroy();
    }

    @BeforeEach
    void setUp() {
        RedisTestContainer.flush(redis);
    }

    @Test
    @DisplayName("기본값: 20회까지 허용하고 21번째에 잠금이 걸린다")
    void allowsUpToLimitThenLocks() {
        SlidingWindowRateLimiter limiter = limiter(DEFAULT_POLICY);

        for (int i = 0; i < 20; i++) {
            assertThat(limiter.tryAcquire(SUBJECT).allowed()).as("%d번째 요청", i + 1).isTrue();
            clock.advance(Duration.ofMinutes(1));
        }
        Decision rejected = limiter.tryAcquire(SUBJECT);

        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.newlyLocked()).isTrue();
        // 첫 요청이 윈도우를 벗어나는 시각(24시간 - 20분)이 최소 잠금 1시간보다 늦으므로 그때까지 막는다
        assertThat(rejected.retryAfter()).isEqualTo(Duration.ofHours(24).minusMinutes(20));
    }

    @Test
    @DisplayName("잠금 중에는 세지 않고, 거절한 요청은 윈도우에 기록하지 않는다")
    void doesNotRecordRejectedRequests() {
        SlidingWindowRateLimiter limiter = limiter(DEFAULT_POLICY);
        acquire(limiter, 20);

        List<Decision> rejected = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            clock.advance(Duration.ofMinutes(2));
            rejected.add(limiter.tryAcquire(SUBJECT));
        }

        assertThat(rejected).noneMatch(Decision::allowed);
        assertThat(redis.opsForZSet().zCard(PREFIX + "window:" + SUBJECT)).isEqualTo(20);
        // 잠금은 처음 넘은 요청에서 한 번만 걸린다
        assertThat(rejected.stream().filter(Decision::newlyLocked).count()).isEqualTo(1);
    }

    @Test
    @DisplayName("거절하며 알려준 시간이 지나면, 그 사이 몇 번을 다시 시도했든 실제로 허용된다")
    void allowsAgainExactlyAfterRetryAfter() {
        SlidingWindowRateLimiter limiter = limiter(DEFAULT_POLICY);
        acquire(limiter, 20);
        Duration retryAfter = limiter.tryAcquire(SUBJECT).retryAfter();
        assertThat(retryAfter).isEqualTo(Duration.ofHours(24));

        clock.advance(Duration.ofHours(2));       // 최소 잠금(1시간)은 지났지만 윈도우는 아직 차 있다
        assertThat(limiter.tryAcquire(SUBJECT).allowed()).isFalse();
        clock.advance(retryAfter.minusHours(2).minusMillis(1));
        Decision justBefore = limiter.tryAcquire(SUBJECT);
        assertThat(justBefore.allowed()).isFalse();
        assertThat(justBefore.retryAfter()).isEqualTo(Duration.ofMillis(1));

        clock.advance(Duration.ofMillis(1));
        assertThat(limiter.tryAcquire(SUBJECT).allowed()).isTrue();
    }

    @Test
    @DisplayName("막힌 뒤에도 계속 시도해도 어떤 24시간 구간에서도 20회를 넘지 않고, 다음 날 다시 20회가 허용된다")
    void boundsAcceptedRequestsPerSlidingWindowAndRecovers() {
        SlidingWindowRateLimiter limiter = limiter(DEFAULT_POLICY);
        Instant start = clock.instant();
        List<Instant> accepted = new ArrayList<>();

        // 사흘 동안 10분마다 시도한다
        for (int i = 0; i < 3 * 24 * 6; i++) {
            if (limiter.tryAcquire(SUBJECT).allowed()) {
                accepted.add(clock.instant());
            }
            clock.advance(Duration.ofMinutes(10));
        }

        for (Instant at : accepted) {
            long inWindow = accepted.stream()
                    .filter(other -> !other.isAfter(at) && other.isAfter(at.minus(Duration.ofHours(24))))
                    .count();
            assertThat(inWindow).as("%s 직전 24시간의 허용 횟수", at).isLessThanOrEqualTo(20);
        }
        assertThat(acceptedBetween(accepted, start, 0, 24)).isEqualTo(20);
        // 거절을 기록하던 옛 스크립트라면 재시도가 윈도우를 채워 둘째 날부터 0 이다
        assertThat(acceptedBetween(accepted, start, 24, 48)).isEqualTo(20);
        assertThat(acceptedBetween(accepted, start, 48, 72)).isEqualTo(20);
    }

    @Test
    @DisplayName("윈도우에 자리가 나도 최소 잠금 시간 동안은 막는다")
    void keepsLockEvenWhenWindowHasRoom() {
        SlidingWindowRateLimiter limiter = limiter(new RateLimitPolicy(Duration.ofMinutes(10), 2, Duration.ofHours(1)));
        acquire(limiter, 2);
        clock.advance(Duration.ofMinutes(1));
        assertThat(limiter.tryAcquire(SUBJECT).retryAfter()).isEqualTo(Duration.ofHours(1));

        clock.advance(Duration.ofMinutes(10));   // 윈도우는 비었지만 잠금은 50분 남았다
        Decision locked = limiter.tryAcquire(SUBJECT);
        assertThat(locked.allowed()).isFalse();
        assertThat(locked.newlyLocked()).isFalse();
        assertThat(locked.retryAfter()).isEqualTo(Duration.ofMinutes(50));

        clock.advance(Duration.ofMinutes(50));
        assertThat(limiter.tryAcquire(SUBJECT).allowed()).isTrue();
    }

    @Test
    @DisplayName("대상이 다르면 서로 영향을 주지 않는다")
    void countsEachSubjectSeparately() {
        SlidingWindowRateLimiter limiter = limiter(DEFAULT_POLICY);
        acquire(limiter, 20);
        assertThat(limiter.tryAcquire(SUBJECT).allowed()).isFalse();

        assertThat(limiter.tryAcquire("other-subject").allowed()).isTrue();
    }

    @Test
    @DisplayName("네임스페이스가 다르면 같은 대상이라도 카운터가 섞이지 않는다")
    void countsEachNamespaceSeparately() {
        SlidingWindowRateLimiter subscription = limiter(DEFAULT_POLICY);
        SlidingWindowRateLimiter other = new SlidingWindowRateLimiter(redis, "other:ratelimit:", DEFAULT_POLICY, clock);
        acquire(subscription, 20);
        assertThat(subscription.tryAcquire(SUBJECT).allowed()).isFalse();

        assertThat(other.tryAcquire(SUBJECT).allowed()).isTrue();
    }

    @Test
    @DisplayName("키는 네임스페이스 아래 두 개뿐이고 둘 다 TTL 이 있다")
    void storesOnlyNamespacedKeysWithTtl() {
        SlidingWindowRateLimiter limiter = limiter(DEFAULT_POLICY);
        acquire(limiter, 20);
        limiter.tryAcquire(SUBJECT);

        assertThat(allKeys()).containsExactlyInAnyOrder(PREFIX + "window:" + SUBJECT, PREFIX + "lock:" + SUBJECT);
        assertThat(redis.getExpire(PREFIX + "window:" + SUBJECT, TimeUnit.SECONDS))
                .isBetween(Duration.ofHours(24).toSeconds() - 60, Duration.ofHours(24).toSeconds());
        // 잠금 키는 막는 시간(여기서는 윈도우에 자리가 나는 24시간 뒤)만큼만 산다
        assertThat(redis.getExpire(PREFIX + "lock:" + SUBJECT, TimeUnit.SECONDS))
                .isBetween(Duration.ofHours(24).toSeconds() - 60, Duration.ofHours(24).toSeconds());
    }

    @Test
    @DisplayName("동시에 몰려도 한도만큼만 허용한다")
    void allowsExactlyLimitUnderConcurrency() throws Exception {
        SlidingWindowRateLimiter limiter = limiter(DEFAULT_POLICY);
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            List<Callable<Boolean>> calls = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                calls.add(() -> limiter.tryAcquire(SUBJECT).allowed());
            }

            long allowed = 0;
            for (Future<Boolean> result : pool.invokeAll(calls)) {
                if (result.get()) {
                    allowed++;
                }
            }

            assertThat(allowed).isEqualTo(20);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Redis 에 연결할 수 없으면 예외를 던진다(통과 여부는 호출자가 정한다)")
    void throwsWhenRedisIsUnreachable() {
        LettuceConnectionFactory broken = UnreachableRedis.connectionFactory();
        try {
            SlidingWindowRateLimiter limiter =
                    new SlidingWindowRateLimiter(new StringRedisTemplate(broken), PREFIX, DEFAULT_POLICY, clock);

            assertThatThrownBy(() -> limiter.tryAcquire(SUBJECT)).isInstanceOf(RuntimeException.class);
        } finally {
            broken.destroy();
        }
    }

    @Test
    @DisplayName("키 접두어가 콜론으로 끝나지 않으면 만들 수 없다")
    void rejectsPrefixWithoutTrailingColon() {
        assertThatThrownBy(() -> new SlidingWindowRateLimiter(redis, "subscription:ratelimit", DEFAULT_POLICY, clock))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private SlidingWindowRateLimiter limiter(RateLimitPolicy policy) {
        return new SlidingWindowRateLimiter(redis, PREFIX, policy, clock);
    }

    /** 같은 시각에 {@code times} 번 허용받는다. */
    private void acquire(SlidingWindowRateLimiter limiter, int times) {
        for (int i = 0; i < times; i++) {
            assertThat(limiter.tryAcquire(SUBJECT).allowed()).isTrue();
        }
    }

    private long acceptedBetween(List<Instant> accepted, Instant start, int fromHour, int toHour) {
        Instant from = start.plus(Duration.ofHours(fromHour));
        Instant to = start.plus(Duration.ofHours(toHour));
        return accepted.stream().filter(at -> !at.isBefore(from) && at.isBefore(to)).count();
    }

    private List<String> allKeys() {
        List<String> keys = new ArrayList<>();
        try (Cursor<String> cursor = redis.scan(ScanOptions.scanOptions().match("*").count(100).build())) {
            cursor.forEachRemaining(keys::add);
        }
        return keys;
    }

    /** 테스트가 원하는 만큼 앞으로 돌릴 수 있는 시계 */
    static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration amount) {
            now = now.plus(amount);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
