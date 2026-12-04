package SDD.smash.domain.recommendation.infrastructure.metrics;

import SDD.smash.domain.recommendation.domain.port.UsageCounter;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.metrics.UsageMetrics;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UsageCounterMetricsAdapter implements UsageCounter {

    private final UsageMetrics usageMetrics;

    @Override
    public void countDetailView(SigunguCode sigunguCode) {
        usageMetrics.detailView(sigunguCode.value());
    }

    @Override
    public void countRecommendRun() {
        usageMetrics.recommendRun();
    }
}
