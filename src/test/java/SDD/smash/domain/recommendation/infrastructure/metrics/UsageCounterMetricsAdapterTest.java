package SDD.smash.domain.recommendation.infrastructure.metrics;

import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.metrics.UsageMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UsageCounterMetricsAdapterTest {

    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final UsageCounterMetricsAdapter adapter = new UsageCounterMetricsAdapter(new UsageMetrics(registry));

    @Test
    @DisplayName("상세 조회는 시군구 코드 값을 태그로 센다")
    void countsDetailViewWithSigunguCodeValue() {
        adapter.countDetailView(SigunguCode.of("47170"));

        assertThat(registry.get("smash.usage.detail.views").tag("sigungu", "47170").counter().count())
                .isEqualTo(1.0d);
    }

    @Test
    @DisplayName("추천 실행을 센다")
    void countsRecommendRun() {
        adapter.countRecommendRun();

        assertThat(registry.get("smash.usage.recommend.runs").counter().count()).isEqualTo(1.0d);
    }
}
