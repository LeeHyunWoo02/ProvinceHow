package SDD.smash.global.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UsageMetricsTest {

    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final UsageMetrics metrics = new UsageMetrics(registry);

    @Test
    @DisplayName("상세 조회는 시군구별 시계열로 누적된다")
    void countsDetailViewsPerSigungu() {
        metrics.detailView("47110");
        metrics.detailView("47110");
        metrics.detailView("52110");

        assertThat(detailViews("47110")).isEqualTo(2.0d);
        assertThat(detailViews("52110")).isEqualTo(1.0d);
    }

    @Test
    @DisplayName("추천 실행은 태그 없는 단일 시계열로 누적된다")
    void countsRecommendRunsWithoutTags() {
        metrics.recommendRun();
        metrics.recommendRun();

        Counter counter = registry.find("smash.usage.recommend.runs").counter();
        assertThat(counter).isNotNull();
        assertThat(counter.count()).isEqualTo(2.0d);
        assertThat(counter.getId().getTags()).isEmpty();
    }

    /** 같은 이름의 메트릭은 태그 키 집합이 같아야 Prometheus 노출이 거부되지 않는다. */
    @Test
    @DisplayName("상세 조회의 모든 시계열이 같은 태그 키(sigungu)를 갖고 추천 실행과 이름이 섞이지 않는다")
    void keepsTagKeysIdenticalAcrossSeries() {
        metrics.detailView("47110");
        metrics.detailView("52110");
        metrics.recommendRun();

        assertThat(registry.find("smash.usage.detail.views").counters())
                .hasSize(2)
                .allSatisfy(counter -> assertThat(counter.getId().getTags())
                        .extracting("key")
                        .containsExactly("sigungu"));
        assertThat(registry.find("smash.usage.recommend.runs").counters()).hasSize(1);
    }

    private double detailViews(String sigungu) {
        Counter counter = registry.find("smash.usage.detail.views").tag("sigungu", sigungu).counter();
        return counter == null ? 0.0d : counter.count();
    }
}
