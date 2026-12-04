package SDD.smash.domain.recommendation.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;

public interface UsageDailyCountJpaRepository extends JpaRepository<UsageDailyCountJpaEntity, Long> {

    /** 있으면 +1, 없으면 1 로 생성한다. 유니크 키 {@code (usage_date, event_type, sigungu_code)} 에 의존한다. */
    @Modifying
    @Query(value = """
            INSERT INTO usage_daily_count (usage_date, event_type, sigungu_code, event_count)
            VALUES (:usageDate, :eventType, :sigunguCode, 1)
            ON DUPLICATE KEY UPDATE event_count = event_count + 1
            """, nativeQuery = true)
    void increment(@Param("usageDate") LocalDate usageDate,
                   @Param("eventType") String eventType,
                   @Param("sigunguCode") String sigunguCode);
}
