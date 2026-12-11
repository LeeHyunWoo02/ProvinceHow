package SDD.smash.domain.subscription.infrastructure.persistence;

import SDD.smash.domain.subscription.domain.model.SubscriptionStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SubscriptionJpaRepository extends JpaRepository<SubscriptionJpaEntity, Long> {

    boolean existsByEmailAndSigunguCode(String email, String sigunguCode);

    Optional<SubscriptionJpaEntity> findByEmailAndSigunguCode(String email, String sigunguCode);

    Optional<SubscriptionJpaEntity> findByConfirmTokenHash(String confirmTokenHash);

    List<SubscriptionJpaEntity> findAllBySigunguCodeAndStatus(String sigunguCode, SubscriptionStatus status);

    /** 같은 이메일의 구독이 이어서 나오도록 이메일 순으로 돌려준다. */
    List<SubscriptionJpaEntity> findAllByStatusOrderByEmailAscIdAsc(SubscriptionStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s FROM SubscriptionJpaEntity s
            WHERE s.email = :email AND s.sigunguCode = :sigunguCode
            """)
    Optional<SubscriptionJpaEntity> findForUpdate(@Param("email") String email,
                                                  @Param("sigunguCode") String sigunguCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SubscriptionJpaEntity s WHERE s.id = :id")
    Optional<SubscriptionJpaEntity> findForUpdateById(@Param("id") Long id);

    @Query("""
            SELECT COUNT(s) FROM SubscriptionJpaEntity s
            WHERE s.email = :email AND s.sigunguCode <> :sigunguCode
              AND s.status = :status AND s.confirmExpiresAt > :now
            """)
    long countOthersByStatusAlive(@Param("email") String email,
                                  @Param("sigunguCode") String sigunguCode,
                                  @Param("status") SubscriptionStatus status,
                                  @Param("now") LocalDateTime now);

    /**
     * 유니크 키 {@code (email, sigungu_code)} 가 겹치면 아무것도 하지 않고 0 을 돌려준다.
     * 동시에 들어온 같은 신청이 예외 없이 한쪽만 저장되게 하려는 것이다.
     */
    @Modifying
    @Query(value = """
            INSERT IGNORE INTO region_subscription
                (email, sigungu_code, status, requested_at, confirm_token_hash,
                 confirm_expires_at, last_mail_sent_at, confirm_mail_count)
            VALUES
                (:email, :sigunguCode, :status, :requestedAt, :confirmTokenHash,
                 :confirmExpiresAt, :lastMailSentAt, :confirmMailCount)
            """, nativeQuery = true)
    int insertIgnore(@Param("email") String email,
                     @Param("sigunguCode") String sigunguCode,
                     @Param("status") String status,
                     @Param("requestedAt") LocalDateTime requestedAt,
                     @Param("confirmTokenHash") String confirmTokenHash,
                     @Param("confirmExpiresAt") LocalDateTime confirmExpiresAt,
                     @Param("lastMailSentAt") LocalDateTime lastMailSentAt,
                     @Param("confirmMailCount") int confirmMailCount);

    @Modifying
    @Query("DELETE FROM SubscriptionJpaEntity s WHERE s.id = :id")
    int deleteOneById(@Param("id") Long id);

    @Modifying
    @Query("DELETE FROM SubscriptionJpaEntity s WHERE s.status = :status AND s.confirmExpiresAt <= :now")
    int deleteByStatusExpired(@Param("status") SubscriptionStatus status, @Param("now") LocalDateTime now);
}
