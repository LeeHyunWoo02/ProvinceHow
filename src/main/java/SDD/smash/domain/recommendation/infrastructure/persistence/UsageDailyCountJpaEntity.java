package SDD.smash.domain.recommendation.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/**
 * {@code usage_daily_count} 테이블 매핑. 날짜(Asia/Seoul) × 이벤트 종류 × 시군구의 누적 건수.
 *
 * <p>쓰기는 {@link UsageDailyCountJpaRepository#increment} 의 upsert 한 문장뿐이라 이 클래스는
 * 스키마 정의 용도다. 개인을 식별하는 컬럼은 두지 않는다.
 */
@Entity
@Table(
        name = "usage_daily_count",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_usage_daily_count_date_event_sigungu",
                        columnNames = {"usage_date", "event_type", "sigungu_code"})
        }
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UsageDailyCountJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "usage_date", nullable = false)
    private LocalDate usageDate;

    /** {@code DETAIL_VIEW} | {@code RECOMMEND_RUN}. 값이 늘어도 DDL 이 필요 없도록 enum 이 아닌 문자열로 둔다. */
    @Column(name = "event_type", length = 30, nullable = false)
    private String eventType;

    /** 지역이 없는 이벤트는 NULL 대신 {@code NONE} 을 넣는다 - 유니크 키의 NULL 은 서로 다른 값이라 upsert 가 매번 새 행을 만든다. */
    @Column(name = "sigungu_code", length = 5, nullable = false)
    private String sigunguCode;

    @Column(name = "event_count", nullable = false)
    private Long eventCount;
}
