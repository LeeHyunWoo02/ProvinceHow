package SDD.smash.global.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RateLimitPolicyTest {

    private static final Duration DAY = Duration.ofHours(24);
    private static final Duration HOUR = Duration.ofHours(1);

    @Test
    @DisplayName("기본값(24시간에 20회, 잠금 1시간)은 유효하다")
    void acceptsDefaults() {
        assertThatCode(() -> new RateLimitPolicy(DAY, 20, HOUR)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("허용 횟수가 0 이하면 만들 수 없다 - 제한이 조용히 꺼지거나 전부 막히지 않게 한다")
    void rejectsNonPositiveCount() {
        assertThatThrownBy(() -> new RateLimitPolicy(DAY, 0, HOUR)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RateLimitPolicy(DAY, -1, HOUR)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("윈도우나 잠금 시간이 없거나 0 이하면 만들 수 없다")
    void rejectsNonPositiveDurations() {
        assertThatThrownBy(() -> new RateLimitPolicy(Duration.ZERO, 20, HOUR)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RateLimitPolicy(null, 20, HOUR)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RateLimitPolicy(DAY, 20, Duration.ofSeconds(-1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RateLimitPolicy(DAY, 20, null)).isInstanceOf(IllegalArgumentException.class);
    }
}
