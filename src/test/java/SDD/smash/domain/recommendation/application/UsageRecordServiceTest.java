package SDD.smash.domain.recommendation.application;

import SDD.smash.domain.recommendation.domain.port.UsageCounter;
import SDD.smash.global.domain.model.SigunguCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;

@ExtendWith(MockitoExtension.class)
class UsageRecordServiceTest {

    private static final SigunguCode ANDONG = SigunguCode.of("47170");

    /** UTC 로는 12월 3일 15:30, 한국 시간으로는 12월 4일 00:30 이다. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-03T15:30:00Z"), ZoneOffset.UTC);
    private static final LocalDate KOREA_TODAY = LocalDate.of(2026, 12, 4);

    @Mock UsageCounter usageCounter;
    @Mock UsageDailyCountService usageDailyCountService;

    UsageRecordService service;

    @BeforeEach
    void setUp() {
        service = new UsageRecordService(usageCounter, usageDailyCountService, CLOCK);
    }

    @Test
    @DisplayName("상세 조회는 카운터와 한국 시간 날짜의 일별 집계에 1건씩 남는다")
    void recordsDetailViewToCounterAndDailyCountOnKoreaDate() {
        service.recordDetailView(ANDONG);

        then(usageCounter).should().countDetailView(ANDONG);
        then(usageDailyCountService).should().incrementDetailView(KOREA_TODAY, ANDONG);
    }

    @Test
    @DisplayName("추천 실행은 카운터와 한국 시간 날짜의 일별 집계에 1건씩 남는다")
    void recordsRecommendRunToCounterAndDailyCountOnKoreaDate() {
        service.recordRecommendRun();

        then(usageCounter).should().countRecommendRun();
        then(usageDailyCountService).should().incrementRecommendRun(KOREA_TODAY);
    }

    @Test
    @DisplayName("일별 집계 저장이 예외를 던져도 호출부로 예외가 나가지 않고 카운터는 남는다")
    void swallowsDailyCountFailure() {
        willThrow(new IllegalStateException("DB down"))
                .given(usageDailyCountService).incrementDetailView(KOREA_TODAY, ANDONG);
        willThrow(new IllegalStateException("DB down"))
                .given(usageDailyCountService).incrementRecommendRun(KOREA_TODAY);

        assertThatCode(() -> service.recordDetailView(ANDONG)).doesNotThrowAnyException();
        assertThatCode(() -> service.recordRecommendRun()).doesNotThrowAnyException();

        then(usageCounter).should().countDetailView(ANDONG);
        then(usageCounter).should().countRecommendRun();
    }

    @Test
    @DisplayName("카운터가 예외를 던져도 호출부로 예외가 나가지 않고 일별 집계는 남는다")
    void swallowsCounterFailure() {
        willThrow(new IllegalStateException("registry closed")).given(usageCounter).countDetailView(ANDONG);
        willThrow(new IllegalStateException("registry closed")).given(usageCounter).countRecommendRun();

        assertThatCode(() -> service.recordDetailView(ANDONG)).doesNotThrowAnyException();
        assertThatCode(() -> service.recordRecommendRun()).doesNotThrowAnyException();

        then(usageDailyCountService).should().incrementDetailView(KOREA_TODAY, ANDONG);
        then(usageDailyCountService).should().incrementRecommendRun(KOREA_TODAY);
    }
}
