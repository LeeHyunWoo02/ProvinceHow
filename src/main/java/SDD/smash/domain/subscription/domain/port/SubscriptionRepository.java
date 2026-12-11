package SDD.smash.domain.subscription.domain.port;

import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.model.SubscriptionId;
import SDD.smash.domain.subscription.domain.model.TokenHash;
import SDD.smash.global.domain.model.SigunguCode;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** 구독 저장소. (이메일, 지역) 조합은 한 건만 존재한다. */
public interface SubscriptionRepository {

    boolean existsBy(EmailAddress email, SigunguCode sigunguCode);

    Optional<Subscription> findBy(EmailAddress email, SigunguCode sigunguCode);

    /** 변경할 목적으로 읽는다. 같은 구독을 바꾸려는 다른 요청은 이 트랜잭션이 끝날 때까지 기다린다. */
    Optional<Subscription> findForChangeBy(EmailAddress email, SigunguCode sigunguCode);

    Optional<Subscription> findForChangeBy(SubscriptionId id);

    Optional<Subscription> findBy(SubscriptionId id);

    Optional<Subscription> findBy(TokenHash confirmTokenHash);

    /** 같은 이메일의 다른 지역 미확정(미만료) 신청 수. */
    long countPendingExcluding(EmailAddress email, SigunguCode sigunguCode, Instant now);

    /** 같은 (이메일, 지역)이 없을 때만 저장한다. 이미 있으면 아무것도 하지 않고 false. */
    boolean saveIfAbsent(Subscription subscription);

    /** 저장된 구독의 변경을 반영한다. */
    void update(Subscription subscription);

    /** 지운 행이 있으면 true. */
    boolean delete(SubscriptionId id);

    /** 확정하지 않은 채 유효 기간이 지난 신청을 지우고 건수를 돌려준다. */
    int deleteExpiredPending(Instant now);

    /** 해당 지역의 확정된 구독. 미확정 신청은 포함하지 않는다. */
    List<Subscription> findConfirmedBy(SigunguCode sigunguCode);

    /** 모든 지역의 확정된 구독. 미확정 신청은 포함하지 않는다. */
    List<Subscription> findAllConfirmed();
}
