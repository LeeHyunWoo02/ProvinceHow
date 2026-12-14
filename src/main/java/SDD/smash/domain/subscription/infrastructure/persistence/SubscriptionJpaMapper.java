package SDD.smash.domain.subscription.infrastructure.persistence;

import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.model.SubscriptionId;
import SDD.smash.domain.subscription.domain.model.TokenHash;
import SDD.smash.global.domain.model.SigunguCode;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** 구독 도메인 모델 ↔ JPA 엔티티 변환. 시각은 DB 에 한국 시간으로 적는다. */
@Component
public class SubscriptionJpaMapper {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    public Subscription toDomain(SubscriptionJpaEntity e) {
        return Subscription.reconstitute(
                SubscriptionId.of(e.getId()),
                EmailAddress.of(e.getEmail()),
                SigunguCode.of(e.getSigunguCode()),
                e.getStatus(),
                toInstant(e.getRequestedAt()),
                toInstant(e.getConfirmedAt()),
                TokenHash.of(e.getConfirmTokenHash()),
                toInstant(e.getConfirmExpiresAt()),
                toInstant(e.getLastMailSentAt()),
                e.getConfirmMailCount(),
                toInstant(e.getNotifiedUntil()));
    }

    public SubscriptionJpaEntity toJpaEntity(Subscription s) {
        return SubscriptionJpaEntity.builder()
                .id(s.id() == null ? null : s.id().value())
                .email(s.email().value())
                .sigunguCode(s.sigunguCode().value())
                .status(s.status())
                .requestedAt(toLocal(s.requestedAt()))
                .confirmedAt(toLocal(s.confirmedAt()))
                .confirmTokenHash(s.confirmTokenHash().value())
                .confirmExpiresAt(toLocal(s.confirmExpiresAt()))
                .lastMailSentAt(toLocal(s.lastMailSentAt()))
                .confirmMailCount(s.confirmMailCount())
                .notifiedUntil(toLocal(s.notifiedUntil()))
                .build();
    }

    public LocalDateTime toLocal(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZONE);
    }

    private Instant toInstant(LocalDateTime local) {
        return local == null ? null : local.atZone(ZONE).toInstant();
    }
}
