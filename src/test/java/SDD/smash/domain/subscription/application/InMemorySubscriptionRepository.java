package SDD.smash.domain.subscription.application;

import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.model.SubscriptionId;
import SDD.smash.domain.subscription.domain.model.TokenHash;
import SDD.smash.domain.subscription.domain.port.SubscriptionRepository;
import SDD.smash.global.domain.model.SigunguCode;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 유스케이스 테스트용 인메모리 저장소. */
class InMemorySubscriptionRepository implements SubscriptionRepository {

    private final Map<Long, Subscription> rows = new LinkedHashMap<>();
    private long sequence = 0;

    List<Subscription> all() {
        return List.copyOf(rows.values());
    }

    @Override
    public boolean existsBy(EmailAddress email, SigunguCode sigunguCode) {
        return findBy(email, sigunguCode).isPresent();
    }

    @Override
    public Optional<Subscription> findBy(EmailAddress email, SigunguCode sigunguCode) {
        return rows.values().stream()
                .filter(s -> s.email().equals(email) && s.sigunguCode().equals(sigunguCode))
                .findFirst();
    }

    @Override
    public Optional<Subscription> findForChangeBy(EmailAddress email, SigunguCode sigunguCode) {
        return findBy(email, sigunguCode);
    }

    @Override
    public Optional<Subscription> findForChangeBy(SubscriptionId id) {
        return findBy(id);
    }

    @Override
    public Optional<Subscription> findBy(SubscriptionId id) {
        return Optional.ofNullable(rows.get(id.value()));
    }

    @Override
    public Optional<Subscription> findBy(TokenHash confirmTokenHash) {
        return rows.values().stream().filter(s -> s.confirmTokenHash().equals(confirmTokenHash)).findFirst();
    }

    @Override
    public long countPendingExcluding(EmailAddress email, SigunguCode sigunguCode, Instant now) {
        return rows.values().stream()
                .filter(s -> s.email().equals(email) && !s.sigunguCode().equals(sigunguCode))
                .filter(s -> !s.isConfirmed() && !s.isExpired(now))
                .count();
    }

    @Override
    public boolean saveIfAbsent(Subscription s) {
        if (existsBy(s.email(), s.sigunguCode())) {
            return false;
        }
        long id = ++sequence;
        rows.put(id, Subscription.reconstitute(SubscriptionId.of(id), s.email(), s.sigunguCode(), s.status(),
                s.requestedAt(), s.confirmedAt(), s.confirmTokenHash(), s.confirmExpiresAt(),
                s.lastMailSentAt(), s.confirmMailCount(), s.notifiedUntil()));
        return true;
    }

    @Override
    public void update(Subscription subscription) {
        rows.put(subscription.id().value(), subscription);
    }

    @Override
    public boolean delete(SubscriptionId id) {
        return rows.remove(id.value()) != null;
    }

    @Override
    public int deleteExpiredPending(Instant now) {
        int before = rows.size();
        rows.values().removeIf(s -> s.isExpired(now));
        return before - rows.size();
    }

    @Override
    public List<Subscription> findConfirmedBy(SigunguCode sigunguCode) {
        return rows.values().stream()
                .filter(s -> s.sigunguCode().equals(sigunguCode) && s.isConfirmed())
                .toList();
    }

    @Override
    public List<Subscription> findAllConfirmed() {
        return rows.values().stream().filter(Subscription::isConfirmed).toList();
    }
}
