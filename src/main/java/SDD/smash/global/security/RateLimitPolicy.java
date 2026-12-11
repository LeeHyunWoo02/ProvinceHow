package SDD.smash.global.security;

import java.time.Duration;

/**
 * 요청 제한 기준. {@code window} 동안 {@code allowedCount} 회까지 허용하고, 넘으면 최소 {@code lock} 동안 막는다.
 *
 * <p>잘못된 값은 기동 시점에 예외로 드러낸다 - 0 이나 음수가 들어와 제한이 조용히 꺼지지 않게 한다.
 */
public record RateLimitPolicy(Duration window, int allowedCount, Duration lock) {

    public RateLimitPolicy {
        if (window == null || window.toMillis() <= 0) {
            throw new IllegalArgumentException("요청 제한 윈도우는 0 보다 커야 합니다: " + window);
        }
        if (allowedCount < 1) {
            throw new IllegalArgumentException("요청 제한 허용 횟수는 1 이상이어야 합니다: " + allowedCount);
        }
        if (lock == null || lock.toMillis() <= 0) {
            throw new IllegalArgumentException("요청 제한 잠금 시간은 0 보다 커야 합니다: " + lock);
        }
    }
}
