package SDD.smash.domain.subscription.infrastructure.persistence;

import SDD.smash.domain.subscription.domain.model.SubscriptionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * {@code region_subscription} 테이블 매핑. (이메일, 시군구) 한 쌍이 한 행이다.
 *
 * <p>개인정보는 이메일뿐이다. IP·User-Agent 같은 값은 두지 않는다. 확인 토큰은 해시만 저장한다.
 * 시각은 한국 시간(Asia/Seoul)으로 적는다.
 */
@Entity
@Table(
        name = "region_subscription",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_region_subscription_email_sigungu",
                        columnNames = {"email", "sigungu_code"}),
                @UniqueConstraint(name = "uk_region_subscription_confirm_token_hash",
                        columnNames = "confirm_token_hash")
        },
        // 지역별 확정 구독자 조회용. email 단독 조회는 유니크 키의 선두 컬럼이 커버한다.
        indexes = @Index(name = "idx_region_subscription_sigungu_status", columnList = "sigungu_code, status")
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class SubscriptionJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "email", length = 254, nullable = false)
    private String email;

    @Column(name = "sigungu_code", length = 5, nullable = false)
    private String sigunguCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 20, nullable = false)
    private SubscriptionStatus status;

    @Column(name = "requested_at", nullable = false)
    private LocalDateTime requestedAt;

    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    /** 확인 토큰 원문의 SHA-256(16진수). */
    @Column(name = "confirm_token_hash", length = 64, nullable = false)
    private String confirmTokenHash;

    @Column(name = "confirm_expires_at", nullable = false)
    private LocalDateTime confirmExpiresAt;

    /** 마지막 확인 메일 시각. 재발송 간격 판단에 쓴다. 발송에 실패하면 비운다. */
    @Column(name = "last_mail_sent_at")
    private LocalDateTime lastMailSentAt;

    /** 이 신청에 보낸 확인 메일 수. 한 신청당 발송 횟수 제한에 쓴다. */
    @Column(name = "confirm_mail_count", nullable = false)
    private Integer confirmMailCount;

    /**
     * 새 정책 알림의 기준 시각. 이 시각까지 처음 수집된 정책은 알렸다.
     * 알림 메일 발송에 성공했을 때만 앞으로 간다. 아직 알림을 보낸 적이 없으면 비어 있다(확정 시각을 쓴다).
     */
    @Column(name = "notified_until")
    private LocalDateTime notifiedUntil;
}
