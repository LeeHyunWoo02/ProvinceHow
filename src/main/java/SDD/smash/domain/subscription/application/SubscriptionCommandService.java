package SDD.smash.domain.subscription.application;

import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.model.SubscriptionId;
import SDD.smash.domain.subscription.domain.model.TokenHash;
import SDD.smash.domain.subscription.domain.port.SubscriptionRepository;
import SDD.smash.domain.subscription.domain.service.ConfirmationMailPolicy;
import SDD.smash.domain.subscription.domain.service.ConfirmationMailPolicy.Decision;
import SDD.smash.global.domain.model.SigunguCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 구독 저장소 변경의 트랜잭션 경계.
 *
 * <p>메일 발송(SMTP)을 DB 트랜잭션 안에 붙잡아 두지 않으려고 {@link SubscriptionService} 와 빈을 나눴다.
 * 여기 메서드는 DB 만 다루고 짧게 끝난다.
 */
@Service
@RequiredArgsConstructor
public class SubscriptionCommandService {

    private final SubscriptionRepository subscriptionRepository;

    /**
     * 신청을 기록하고, 확인 메일을 보내야 하면 그 구독을 돌려준다. empty 면 보내지 않는다.
     *
     * <p>동시에 들어온 같은 신청은 한쪽만 저장에 성공하고, 진 쪽은 기존 구독으로 다시 판단한다.
     */
    @Transactional(transactionManager = "dataTransactionManager")
    public Optional<Subscription> prepareConfirmation(EmailAddress email, SigunguCode sigunguCode,
                                                      TokenHash tokenHash, Instant now,
                                                      ConfirmationMailPolicy policy) {
        long otherPending = subscriptionRepository.countPendingExcluding(email, sigunguCode, now);

        if (!subscriptionRepository.existsBy(email, sigunguCode)) {
            if (policy.decide(Optional.empty(), otherPending, now) == Decision.SKIP) {
                return Optional.empty();
            }
            Subscription fresh = Subscription.request(email, sigunguCode, tokenHash, now, policy.tokenTtl());
            if (subscriptionRepository.saveIfAbsent(fresh)) {
                return subscriptionRepository.findBy(email, sigunguCode);
            }
        }

        Optional<Subscription> existing = subscriptionRepository.findForChangeBy(email, sigunguCode);
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        Subscription subscription = existing.get();
        Decision decision = policy.decide(existing, otherPending, now);
        if (decision == Decision.SKIP) {
            return Optional.empty();
        }
        Subscription updated = (decision == Decision.RESTART)
                ? subscription.restart(tokenHash, now, policy.tokenTtl())
                : subscription.reissue(tokenHash, now, policy.tokenTtl());
        subscriptionRepository.update(updated);
        return Optional.of(updated);
    }

    /** 확인 메일이 나가지 못했을 때 발송 기록을 되돌린다. 그사이 토큰이 바뀌었으면 건드리지 않는다. */
    @Transactional(transactionManager = "dataTransactionManager")
    public void revertConfirmationMail(SubscriptionId id, TokenHash tokenHash) {
        subscriptionRepository.findForChangeBy(id)
                .filter(subscription -> !subscription.isConfirmed())
                .filter(subscription -> subscription.confirmTokenHash().equals(tokenHash))
                .ifPresent(subscription -> subscriptionRepository.update(subscription.mailNotSent()));
    }

    /** 토큰에 해당하는 유효한 신청을 확정한다. 없거나 만료됐으면 empty. 이미 확정됐으면 그대로 돌려준다. */
    @Transactional(transactionManager = "dataTransactionManager")
    public Optional<Subscription> confirm(TokenHash tokenHash, Instant now) {
        Optional<Subscription> found = subscriptionRepository.findBy(tokenHash)
                .filter(subscription -> !subscription.isExpired(now));
        if (found.isEmpty() || found.get().isConfirmed()) {
            return found;
        }
        Subscription confirmed = found.get().confirm(now);
        subscriptionRepository.update(confirmed);
        return Optional.of(confirmed);
    }

    @Transactional(transactionManager = "dataTransactionManager", readOnly = true)
    public Optional<Subscription> findByConfirmToken(TokenHash tokenHash) {
        return subscriptionRepository.findBy(tokenHash);
    }

    @Transactional(transactionManager = "dataTransactionManager", readOnly = true)
    public Optional<Subscription> findById(SubscriptionId id) {
        return subscriptionRepository.findBy(id);
    }

    @Transactional(transactionManager = "dataTransactionManager")
    public boolean delete(SubscriptionId id) {
        return subscriptionRepository.delete(id);
    }

    @Transactional(transactionManager = "dataTransactionManager")
    public int deleteExpiredPending(Instant now) {
        return subscriptionRepository.deleteExpiredPending(now);
    }

    @Transactional(transactionManager = "dataTransactionManager", readOnly = true)
    public List<Subscription> findAllConfirmed() {
        return subscriptionRepository.findAllConfirmed();
    }

    /**
     * 알림 메일을 보낸 구독의 기준 시각을 {@code until} 로 옮긴다. 한 번에 구독 하나만 바꾼다.
     *
     * <p>잠금을 잡고 다시 읽는다. 그사이 수신 거부로 지워졌으면 아무것도 하지 않는다 — 읽어 둔 값으로
     * 저장하면 지워진 구독이 되살아난다.
     */
    @Transactional(transactionManager = "dataTransactionManager")
    public void markNotified(SubscriptionId id, Instant until) {
        subscriptionRepository.findForChangeBy(id)
                .filter(Subscription::isConfirmed)
                .ifPresent(subscription -> {
                    Subscription notified = subscription.notified(until);
                    if (notified != subscription) {
                        subscriptionRepository.update(notified);
                    }
                });
    }
}
