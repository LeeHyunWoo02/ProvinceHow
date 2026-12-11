package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubscriptionTest {

    private static final Instant NOW = Instant.parse("2026-12-04T03:00:00Z");
    private static final Duration TTL = Duration.ofHours(24);
    private static final TokenHash HASH = TokenHash.of("a".repeat(64));
    private static final TokenHash OTHER_HASH = TokenHash.of("b".repeat(64));

    private static Subscription pending() {
        return Subscription.request(EmailAddress.of("user@example.com"), SigunguCode.of("47170"), HASH, NOW, TTL);
    }

    @Test
    @DisplayName("새 신청은 미확정이고 확인 메일 1통을 보낸 것으로 기록된다")
    void newRequestIsPendingWithOneMailRecorded() {
        Subscription subscription = pending();

        assertThat(subscription.isConfirmed()).isFalse();
        assertThat(subscription.status()).isEqualTo(SubscriptionStatus.PENDING);
        assertThat(subscription.confirmExpiresAt()).isEqualTo(NOW.plus(TTL));
        assertThat(subscription.lastMailSentAt()).isEqualTo(NOW);
        assertThat(subscription.confirmMailCount()).isEqualTo(1);
        assertThat(subscription.confirmedAt()).isNull();
    }

    @Test
    @DisplayName("유효 기간 안에 확정하면 확정 상태가 되고 확정 시각이 남는다")
    void confirmsWithinValidity() {
        Instant later = NOW.plus(Duration.ofHours(23));

        Subscription confirmed = pending().confirm(later);

        assertThat(confirmed.isConfirmed()).isTrue();
        assertThat(confirmed.confirmedAt()).isEqualTo(later);
    }

    @Test
    @DisplayName("유효 기간이 지난 신청은 확정할 수 없다")
    void cannotConfirmAfterExpiry() {
        Subscription subscription = pending();
        Instant atExpiry = NOW.plus(TTL);

        assertThat(subscription.isExpired(atExpiry.minusMillis(1))).isFalse();
        assertThat(subscription.isExpired(atExpiry)).isTrue();
        assertThatThrownBy(() -> subscription.confirm(atExpiry))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_LINK_INVALID);
    }

    @Test
    @DisplayName("확정된 구독은 만료되지 않고 다시 확정해도 그대로다")
    void confirmedSubscriptionNeverExpires() {
        Subscription confirmed = pending().confirm(NOW);
        Instant muchLater = NOW.plus(Duration.ofDays(365));

        assertThat(confirmed.isExpired(muchLater)).isFalse();
        assertThat(confirmed.confirm(muchLater)).isSameAs(confirmed);
    }

    @Test
    @DisplayName("재발송하면 토큰과 만료 시각이 바뀌고 발송 횟수가 늘어난다")
    void reissueReplacesTokenAndCountsMail() {
        Instant later = NOW.plus(Duration.ofMinutes(30));

        Subscription reissued = pending().reissue(OTHER_HASH, later, TTL);

        assertThat(reissued.confirmTokenHash()).isEqualTo(OTHER_HASH);
        assertThat(reissued.confirmExpiresAt()).isEqualTo(later.plus(TTL));
        assertThat(reissued.lastMailSentAt()).isEqualTo(later);
        assertThat(reissued.confirmMailCount()).isEqualTo(2);
        assertThat(reissued.requestedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("만료된 신청을 다시 시작하면 발송 횟수와 신청 시각이 처음으로 돌아간다")
    void restartResetsTheRequest() {
        Instant later = NOW.plus(Duration.ofDays(3));

        Subscription restarted = pending().reissue(OTHER_HASH, NOW, TTL).restart(HASH, later, TTL);

        assertThat(restarted.confirmMailCount()).isEqualTo(1);
        assertThat(restarted.requestedAt()).isEqualTo(later);
        assertThat(restarted.isExpired(later)).isFalse();
    }

    @Test
    @DisplayName("발송 실패를 반영하면 마지막 발송 시각이 비고 횟수가 되돌아간다")
    void mailNotSentUndoesTheSendRecord() {
        Subscription reverted = pending().mailNotSent();

        assertThat(reverted.lastMailSentAt()).isNull();
        assertThat(reverted.confirmMailCount()).isZero();
        assertThat(reverted.confirmTokenHash()).isEqualTo(HASH);
    }

    @Test
    @DisplayName("확정된 구독에는 확인 메일 재발송을 기록할 수 없다")
    void confirmedSubscriptionCannotBeReissued() {
        Subscription confirmed = pending().confirm(NOW);

        assertThatThrownBy(() -> confirmed.reissue(OTHER_HASH, NOW, TTL)).isInstanceOf(DomainException.class);
    }

    @Test
    @DisplayName("필수 값이 비면 만들 수 없다")
    void rejectsMissingRequiredValues() {
        assertThatThrownBy(() -> Subscription.request(null, SigunguCode.of("47170"), HASH, NOW, TTL))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThatThrownBy(() -> Subscription.reconstitute(SubscriptionId.of(1L), EmailAddress.of("user@example.com"),
                SigunguCode.of("47170"), SubscriptionStatus.CONFIRMED, NOW, null, HASH, NOW.plus(TTL), NOW, 1, null))
                .isInstanceOf(DomainException.class);
    }

    // ------------------------------------------------------------------ 새 정책 알림 기준 시각

    @Test
    @DisplayName("알림을 보낸 적이 없으면 확정 시각 이후의 정책이 알림 대상이다")
    void newPoliciesSinceStartsAtConfirmation() {
        Instant confirmedAt = NOW.plus(Duration.ofHours(1));

        Subscription confirmed = pending().confirm(confirmedAt);

        assertThat(confirmed.notifiedUntil()).isNull();
        assertThat(confirmed.newPoliciesSince()).isEqualTo(confirmedAt);
    }

    @Test
    @DisplayName("알림을 보내면 기준 시각이 그 시각으로 옮겨 간다")
    void notifiedMovesTheCursorForward() {
        Subscription confirmed = pending().confirm(NOW);
        Instant sentAt = NOW.plus(Duration.ofDays(1));

        Subscription notified = confirmed.notified(sentAt);

        assertThat(notified.notifiedUntil()).isEqualTo(sentAt);
        assertThat(notified.newPoliciesSince()).isEqualTo(sentAt);
        assertThat(notified.confirmedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("기준 시각은 뒤로 가지 않는다")
    void notifiedNeverMovesTheCursorBackward() {
        Instant sentAt = NOW.plus(Duration.ofDays(2));
        Subscription notified = pending().confirm(NOW).notified(sentAt);

        assertThat(notified.notified(sentAt)).isSameAs(notified);
        assertThat(notified.notified(sentAt.minusSeconds(1))).isSameAs(notified);
        assertThat(pending().confirm(NOW).notified(NOW.minusSeconds(1)).notifiedUntil()).isNull();
    }

    @Test
    @DisplayName("확정되지 않은 구독은 알림 대상이 아니다")
    void pendingSubscriptionHasNoNotificationCursor() {
        Subscription pending = pending();

        assertThatThrownBy(pending::newPoliciesSince)
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThatThrownBy(() -> pending.notified(NOW))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("미확정 구독에는 알림 기록이 있을 수 없다")
    void rejectsNotificationRecordOnPendingSubscription() {
        assertThatThrownBy(() -> Subscription.reconstitute(SubscriptionId.of(1L), EmailAddress.of("user@example.com"),
                SigunguCode.of("47170"), SubscriptionStatus.PENDING, NOW, null, HASH, NOW.plus(TTL), NOW, 1, NOW))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
