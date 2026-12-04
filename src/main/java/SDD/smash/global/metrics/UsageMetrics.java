package SDD.smash.global.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 서비스 내 사용자 행동(지역 상세 조회, 추천 실행)을 세는 계측기.
 *
 * <p>메트릭: {@code smash_usage_detail_views_total{sigungu}}, {@code smash_usage_recommend_runs_total}
 *
 * <p>두 대상은 태그 구성이 달라(상세 조회만 시군구 태그) 메트릭 이름을 따로 둔다.
 * {@code sigungu} 에는 존재가 검증된 시군구 코드만 넣는다 - 임의 문자열이 들어가면 시계열이 무한히 늘어난다.
 *
 * <p>호출 위치는 {@code infrastructure} 어댑터다. 도메인·애플리케이션 계층은 이 클래스를 알지 못한다.
 */
@Component
@RequiredArgsConstructor
public class UsageMetrics {

    private static final String DETAIL_VIEWS = "smash.usage.detail.views";
    private static final String RECOMMEND_RUNS = "smash.usage.recommend.runs";

    private final MeterRegistry registry;

    public void detailView(String sigungu) {
        Counter.builder(DETAIL_VIEWS)
                .description("지역 상세 조회 성공 횟수")
                .tag("sigungu", sigungu)
                .register(registry)
                .increment();
    }

    public void recommendRun() {
        Counter.builder(RECOMMEND_RUNS)
                .description("추천 실행 성공 횟수")
                .register(registry)
                .increment();
    }
}
