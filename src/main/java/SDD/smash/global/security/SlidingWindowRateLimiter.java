package SDD.smash.global.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Redis ZSET 으로 세는 슬라이딩 윈도우 요청 제한. 확인과 기록을 Lua 스크립트 한 번으로 원자적으로 한다.
 *
 * <p>한도를 넘으면 <b>윈도우에 자리가 날 때까지, 최소 잠금 시간만큼</b> 막는다. 그래서 거절하며 알려준 시간이
 * 지나면 실제로 다시 허용되고, 허용 횟수는 어떤 윈도우 구간에서도 한도를 넘지 않는다.
 *
 * <p>{@link ApiRateLimitService} 의 스크립트와 달리 <b>거절한 요청은 기록하지 않는다.</b> 거절까지 기록하면
 * 잠금이 풀릴 때마다 다시 시도하는 쪽은 그 시도들이 윈도우를 채워 영영 풀리지 않는다.
 *
 * <p>키는 {@code <keyPrefix>window:<대상>}(ZSET, TTL=윈도우) 과 {@code <keyPrefix>lock:<대상>}(String, TTL=막는 시간)
 * 이다. 대상은 호출자가 해시한 값이어야 한다(IP 원문을 넘기지 않는다).
 */
@Slf4j
public class SlidingWindowRateLimiter {

    /*
     * ARGV: 1=지금(ms) 2=윈도우(ms) 3=한도 4=최소 잠금(ms) 5=기록할 멤버
     * 반환: {다시 시도할 수 있을 때까지 남은 ms(0 이면 허용), 이번 호출로 잠금이 새로 걸렸으면 1}
     * 시간은 전부 호출자가 준 '지금'으로 판단한다(잠금 키의 값 = 잠금이 끝나는 시각).
     */
    private static final String LUA = """
            local windowKey = KEYS[1]
            local lockKey   = KEYS[2]
            local now       = tonumber(ARGV[1])
            local windowMs  = tonumber(ARGV[2])
            local limit     = tonumber(ARGV[3])
            local lockMs    = tonumber(ARGV[4])

            local lockedUntil = tonumber(redis.call('GET', lockKey) or '0')
            if lockedUntil > now then
              return {lockedUntil - now, 0}
            end

            redis.call('ZREMRANGEBYSCORE', windowKey, '-inf', now - windowMs)
            local count = redis.call('ZCARD', windowKey)

            if count >= limit then
              -- 자리가 나려면 (count - limit) 번째로 오래된 기록까지 윈도우를 벗어나야 한다
              local oldest = redis.call('ZRANGE', windowKey, count - limit, count - limit, 'WITHSCORES')
              local blockMs = math.max(lockMs, tonumber(oldest[2]) + windowMs - now)
              redis.call('SET', lockKey, string.format('%.0f', now + blockMs), 'PX', blockMs)
              return {blockMs, 1}
            end

            redis.call('ZADD', windowKey, now, ARGV[5])
            redis.call('PEXPIRE', windowKey, windowMs)
            return {0, 0}
            """;

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> SCRIPT = new DefaultRedisScript<>(LUA, List.class);

    private final StringRedisTemplate redis;
    private final String keyPrefix;
    private final RateLimitPolicy policy;
    private final Clock clock;

    /** @param keyPrefix 콜론으로 끝나는 네임스페이스. 예: {@code subscription:ratelimit:} */
    public SlidingWindowRateLimiter(StringRedisTemplate redis, String keyPrefix, RateLimitPolicy policy, Clock clock) {
        if (keyPrefix == null || !keyPrefix.endsWith(":")) {
            throw new IllegalArgumentException("요청 제한 키 접두어는 콜론으로 끝나야 합니다: " + keyPrefix);
        }
        this.redis = redis;
        this.keyPrefix = keyPrefix;
        this.policy = policy;
        this.clock = clock;
        log.info("[ratelimit] {} window={}, allowedCount={}, lock={}",
                keyPrefix, policy.window(), policy.allowedCount(), policy.lock());
    }

    /**
     * 허용하면 요청을 기록한다. Redis 호출이 실패하면 예외를 그대로 던진다 - 통과시킬지는 호출자가 정한다.
     *
     * @param subject 제한 단위(해시한 IP)
     */
    public Decision tryAcquire(String subject) {
        long now = clock.millis();

        List<?> result = redis.execute(SCRIPT,
                List.of(keyPrefix + "window:" + subject, keyPrefix + "lock:" + subject),
                String.valueOf(now),
                String.valueOf(policy.window().toMillis()),
                String.valueOf(policy.allowedCount()),
                String.valueOf(policy.lock().toMillis()),
                now + "-" + UUID.randomUUID());

        if (result == null || result.size() < 2) {
            throw new IllegalStateException("요청 제한 스크립트가 결과를 돌려주지 않았습니다.");
        }
        long retryAfterMs = ((Number) result.get(0)).longValue();
        boolean newlyLocked = ((Number) result.get(1)).longValue() == 1L;
        return new Decision(retryAfterMs <= 0, Duration.ofMillis(Math.max(0, retryAfterMs)), newlyLocked);
    }

    /**
     * @param allowed     허용 여부
     * @param retryAfter  거절일 때 다시 시도할 수 있을 때까지 남은 시간
     * @param newlyLocked 이번 요청으로 잠금이 새로 걸렸는지(로그를 잠금당 한 번만 남기기 위한 값)
     */
    public record Decision(boolean allowed, Duration retryAfter, boolean newlyLocked) {

        /** Retry-After 헤더 값. 올림하며 최소 1초 */
        public long retryAfterSeconds() {
            return Math.max(1, (retryAfter.toMillis() + 999) / 1000);
        }
    }
}
