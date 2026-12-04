package SDD.smash.global.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MailMetricsTest {

    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final MailMetrics metrics = new MailMetrics(registry);

    @Test
    @DisplayName("성공/실패/건너뜀이 outcome 태그로 구분돼 누적된다")
    void countsEachOutcomeUnderItsOwnTag() {
        metrics.success("confirmation");
        metrics.failure("confirmation");
        metrics.failure("confirmation");
        metrics.skipped("confirmation");

        assertThat(count("confirmation", "success")).isEqualTo(1.0d);
        assertThat(count("confirmation", "failure")).isEqualTo(2.0d);
        assertThat(count("confirmation", "skipped")).isEqualTo(1.0d);
    }

    @Test
    @DisplayName("모든 시계열이 같은 태그 키(outcome, type)를 갖는다")
    void keepsTagKeysIdenticalAcrossSeries() {
        metrics.success("confirmation");
        metrics.failure("policy-alert");
        metrics.skipped("confirmation");

        assertThat(registry.find("smash.mail.sends").counters())
                .hasSize(3)
                .allSatisfy(counter -> assertThat(counter.getId().getTags())
                        .extracting("key")
                        .containsExactly("outcome", "type"));
    }

    private double count(String type, String outcome) {
        Counter counter = registry.find("smash.mail.sends")
                .tag("type", type).tag("outcome", outcome).counter();
        return counter == null ? 0.0d : counter.count();
    }
}
