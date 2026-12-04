package SDD.smash.domain.recommendation.application;

import SDD.smash.domain.recommendation.domain.port.UsageCounter;
import SDD.smash.global.domain.model.SigunguCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 사용 행동(지역 상세 조회, 추천 실행)을 기록하는 유스케이스.
 *
 * <p>카운터와 일별 집계 두 곳에 남기며, <b>어느 쪽이 실패해도 예외를 밖으로 내보내지 않는다</b> -
 * 계측 때문에 사용자 응답이 실패하면 안 된다. 실패한 1건은 버린다(재시도 없음).
 * 호출부는 요청이 성공한 뒤에만 부른다. 개인을 식별하는 값은 받지 않는다.
 */
@Service
@Slf4j
public class UsageRecordService {

    /** 일별 집계의 날짜 기준 시간대. */
    public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private final UsageCounter usageCounter;
    private final UsageDailyCountService usageDailyCountService;
    private final Clock clock;

    @Autowired
    public UsageRecordService(UsageCounter usageCounter, UsageDailyCountService usageDailyCountService) {
        this(usageCounter, usageDailyCountService, Clock.system(ZONE));
    }

    /** 테스트에서 고정 {@link Clock} 을 넣기 위한 생성자. */
    public UsageRecordService(UsageCounter usageCounter, UsageDailyCountService usageDailyCountService,
                              Clock clock) {
        this.usageCounter = usageCounter;
        this.usageDailyCountService = usageDailyCountService;
        this.clock = clock;
    }

    public void recordDetailView(SigunguCode sigunguCode) {
        quietly("detail-view counter", () -> usageCounter.countDetailView(sigunguCode));
        quietly("detail-view daily", () -> usageDailyCountService.incrementDetailView(today(), sigunguCode));
    }

    public void recordRecommendRun() {
        quietly("recommend-run counter", usageCounter::countRecommendRun);
        quietly("recommend-run daily", () -> usageDailyCountService.incrementRecommendRun(today()));
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ZONE));
    }

    private void quietly(String target, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.warn("[usage] 기록 실패 target={} - 이 1건은 버린다", target, e);
        }
    }
}
