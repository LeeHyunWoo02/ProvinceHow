package SDD.smash.domain.subscription.infrastructure.persistence;

import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.model.SubscriptionId;
import SDD.smash.domain.subscription.domain.model.SubscriptionStatus;
import SDD.smash.domain.subscription.domain.model.TokenHash;
import SDD.smash.global.domain.model.SigunguCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class SubscriptionJpaMapperTest {

    private static final Instant NOW = Instant.parse("2026-12-04T03:00:00Z");

    private final SubscriptionJpaMapper mapper = new SubscriptionJpaMapper();

    @Test
    @DisplayName("확정된 구독이 도메인 → JPA → 도메인 왕복에서 값이 보존된다")
    void roundTripsConfirmedSubscription() {
        Subscription original = Subscription.reconstitute(SubscriptionId.of(3L), EmailAddress.of("user@example.com"),
                SigunguCode.of("47170"), SubscriptionStatus.CONFIRMED, NOW, NOW.plusSeconds(90),
                TokenHash.of("a".repeat(64)), NOW.plusSeconds(86_400), NOW, 2, NOW.plusSeconds(3_600));

        Subscription restored = mapper.toDomain(mapper.toJpaEntity(original));

        assertThat(restored).usingRecursiveComparison().isEqualTo(original);
        assertThat(restored.notifiedUntil()).isEqualTo(NOW.plusSeconds(3_600));
    }

    @Test
    @DisplayName("알림을 보낸 적이 없는 구독은 알림 기준 시각 컬럼이 비어 있다")
    void leavesNotifiedUntilEmptyBeforeFirstNotification() {
        Subscription confirmed = Subscription.reconstitute(SubscriptionId.of(4L), EmailAddress.of("user@example.com"),
                SigunguCode.of("47170"), SubscriptionStatus.CONFIRMED, NOW, NOW.plusSeconds(90),
                TokenHash.of("c".repeat(64)), NOW.plusSeconds(86_400), NOW, 1, null);

        assertThat(mapper.toJpaEntity(confirmed).getNotifiedUntil()).isNull();
        assertThat(mapper.toDomain(mapper.toJpaEntity(confirmed)).newPoliciesSince()).isEqualTo(NOW.plusSeconds(90));
    }

    @Test
    @DisplayName("저장 전(ID 없음)이고 비어 있는 시각이 있는 미확정 신청도 그대로 옮겨진다")
    void mapsNewPendingRequestWithNulls() {
        Subscription pending = Subscription.request(EmailAddress.of("user@example.com"), SigunguCode.of("47170"),
                TokenHash.of("b".repeat(64)), NOW, Duration.ofHours(24)).mailNotSent();

        SubscriptionJpaEntity entity = mapper.toJpaEntity(pending);

        assertThat(entity.getId()).isNull();
        assertThat(entity.getConfirmedAt()).isNull();
        assertThat(entity.getLastMailSentAt()).isNull();
        assertThat(entity.getStatus()).isEqualTo(SubscriptionStatus.PENDING);
        assertThat(entity.getConfirmMailCount()).isZero();
    }

    @Test
    @DisplayName("시각은 DB 에 한국 시간으로 적는다")
    void writesTimesInSeoulTime() {
        assertThat(mapper.toLocal(NOW)).isEqualTo(LocalDateTime.of(2026, 12, 4, 12, 0, 0));
        assertThat(mapper.toLocal(null)).isNull();
    }
}
