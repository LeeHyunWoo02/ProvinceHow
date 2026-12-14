package SDD.smash.domain.subscription.infrastructure.persistence;

import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.model.SubscriptionId;
import SDD.smash.domain.subscription.domain.model.SubscriptionStatus;
import SDD.smash.domain.subscription.domain.model.TokenHash;
import SDD.smash.domain.subscription.domain.port.SubscriptionRepository;
import SDD.smash.global.domain.model.SigunguCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class SubscriptionRepositoryAdapter implements SubscriptionRepository {

    private final SubscriptionJpaRepository jpaRepository;
    private final SubscriptionJpaMapper mapper;

    @Override
    public boolean existsBy(EmailAddress email, SigunguCode sigunguCode) {
        return jpaRepository.existsByEmailAndSigunguCode(email.value(), sigunguCode.value());
    }

    @Override
    public Optional<Subscription> findBy(EmailAddress email, SigunguCode sigunguCode) {
        return jpaRepository.findByEmailAndSigunguCode(email.value(), sigunguCode.value()).map(mapper::toDomain);
    }

    @Override
    public Optional<Subscription> findForChangeBy(EmailAddress email, SigunguCode sigunguCode) {
        return jpaRepository.findForUpdate(email.value(), sigunguCode.value()).map(mapper::toDomain);
    }

    @Override
    public Optional<Subscription> findForChangeBy(SubscriptionId id) {
        return jpaRepository.findForUpdateById(id.value()).map(mapper::toDomain);
    }

    @Override
    public Optional<Subscription> findBy(SubscriptionId id) {
        return jpaRepository.findById(id.value()).map(mapper::toDomain);
    }

    @Override
    public Optional<Subscription> findBy(TokenHash confirmTokenHash) {
        return jpaRepository.findByConfirmTokenHash(confirmTokenHash.value()).map(mapper::toDomain);
    }

    @Override
    public long countPendingExcluding(EmailAddress email, SigunguCode sigunguCode, Instant now) {
        return jpaRepository.countOthersByStatusAlive(
                email.value(), sigunguCode.value(), SubscriptionStatus.PENDING, mapper.toLocal(now));
    }

    @Override
    public boolean saveIfAbsent(Subscription subscription) {
        SubscriptionJpaEntity e = mapper.toJpaEntity(subscription);
        return jpaRepository.insertIgnore(e.getEmail(), e.getSigunguCode(), e.getStatus().name(),
                e.getRequestedAt(), e.getConfirmTokenHash(), e.getConfirmExpiresAt(),
                e.getLastMailSentAt(), e.getConfirmMailCount()) == 1;
    }

    @Override
    public void update(Subscription subscription) {
        jpaRepository.save(mapper.toJpaEntity(subscription));
    }

    @Override
    public boolean delete(SubscriptionId id) {
        return jpaRepository.deleteOneById(id.value()) > 0;
    }

    @Override
    public int deleteExpiredPending(Instant now) {
        return jpaRepository.deleteByStatusExpired(SubscriptionStatus.PENDING, mapper.toLocal(now));
    }

    @Override
    public List<Subscription> findConfirmedBy(SigunguCode sigunguCode) {
        return jpaRepository.findAllBySigunguCodeAndStatus(sigunguCode.value(), SubscriptionStatus.CONFIRMED)
                .stream().map(mapper::toDomain).toList();
    }

    @Override
    public List<Subscription> findAllConfirmed() {
        return jpaRepository.findAllByStatusOrderByEmailAscIdAsc(SubscriptionStatus.CONFIRMED)
                .stream().map(mapper::toDomain).toList();
    }
}
