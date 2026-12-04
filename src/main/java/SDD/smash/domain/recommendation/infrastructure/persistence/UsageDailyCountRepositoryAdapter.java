package SDD.smash.domain.recommendation.infrastructure.persistence;

import SDD.smash.domain.recommendation.domain.port.UsageDailyCountRepository;
import SDD.smash.global.domain.model.SigunguCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;

@Repository
@RequiredArgsConstructor
public class UsageDailyCountRepositoryAdapter implements UsageDailyCountRepository {

    static final String DETAIL_VIEW = "DETAIL_VIEW";
    static final String RECOMMEND_RUN = "RECOMMEND_RUN";

    /** 지역이 없는 이벤트의 시군구 컬럼 값. 시군구 코드는 숫자 5자리라 겹치지 않는다. */
    static final String NO_SIGUNGU = "NONE";

    private final UsageDailyCountJpaRepository usageDailyCountJpaRepository;

    @Override
    public void incrementDetailView(LocalDate date, SigunguCode sigunguCode) {
        usageDailyCountJpaRepository.increment(date, DETAIL_VIEW, sigunguCode.value());
    }

    @Override
    public void incrementRecommendRun(LocalDate date) {
        usageDailyCountJpaRepository.increment(date, RECOMMEND_RUN, NO_SIGUNGU);
    }
}
