package SDD.smash.domain.recommendation.application;

import SDD.smash.domain.recommendation.domain.port.UsageDailyCountRepository;
import SDD.smash.global.domain.model.SigunguCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * 일별 사용 건수 쓰기의 트랜잭션 경계.
 *
 * <p>{@code REQUIRES_NEW} 로 호출부의 (읽기 전용) 트랜잭션과 분리한다. 실패 흡수는
 * {@link UsageRecordService} 가 한다 - 커밋 실패는 프록시 밖에서만 잡히므로 빈을 나눴다.
 */
@Service
@RequiredArgsConstructor
public class UsageDailyCountService {

    private final UsageDailyCountRepository usageDailyCountRepository;

    @Transactional(transactionManager = "dataTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public void incrementDetailView(LocalDate date, SigunguCode sigunguCode) {
        usageDailyCountRepository.incrementDetailView(date, sigunguCode);
    }

    @Transactional(transactionManager = "dataTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public void incrementRecommendRun(LocalDate date) {
        usageDailyCountRepository.incrementRecommendRun(date);
    }
}
