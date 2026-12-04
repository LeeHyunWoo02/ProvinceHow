package SDD.smash.domain.recommendation.infrastructure.persistence;

import SDD.smash.global.domain.model.SigunguCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;

import static org.mockito.BDDMockito.then;

@ExtendWith(MockitoExtension.class)
class UsageDailyCountRepositoryAdapterTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 4);

    @Mock UsageDailyCountJpaRepository jpaRepository;

    @InjectMocks UsageDailyCountRepositoryAdapter adapter;

    @Test
    @DisplayName("상세 조회는 DETAIL_VIEW 와 시군구 코드로 upsert 한다")
    void incrementsDetailViewWithSigunguCode() {
        adapter.incrementDetailView(DATE, SigunguCode.of("47170"));

        then(jpaRepository).should().increment(DATE, "DETAIL_VIEW", "47170");
    }

    @Test
    @DisplayName("추천 실행은 시군구 컬럼에 NULL 대신 NONE 을 넣어 upsert 한다")
    void incrementsRecommendRunWithSentinelInsteadOfNull() {
        adapter.incrementRecommendRun(DATE);

        then(jpaRepository).should().increment(DATE, "RECOMMEND_RUN", "NONE");
    }
}
