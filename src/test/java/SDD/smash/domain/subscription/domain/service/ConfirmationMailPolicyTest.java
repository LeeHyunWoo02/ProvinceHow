package SDD.smash.domain.subscription.domain.service;

import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.model.TokenHash;
import SDD.smash.domain.subscription.domain.service.ConfirmationMailPolicy.Decision;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.exception.DomainException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfirmationMailPolicyTest {

    private static final Instant NOW = Instant.parse("2026-12-04T03:00:00Z");
    private static final Duration TTL = Duration.ofHours(24);
    private static final Duration INTERVAL = Duration.ofMinutes(10);
    private static final TokenHash HASH = TokenHash.of("a".repeat(64));

    /** 재발송 간격 10분, 한 신청당 3통, 한 이메일의 미확정 신청 5건 */
    private final ConfirmationMailPolicy policy = new ConfirmationMailPolicy(TTL, INTERVAL, 3, 5);

    private static Subscription pendingAt(Instant requestedAt) {
        return Subscription.request(EmailAddress.of("user@example.com"), SigunguCode.of("47170"),
                HASH, requestedAt, TTL);
    }

    @Test
    @DisplayName("처음 보는 (이메일, 지역)은 새로 보낸다")
    void sendsForUnknownSubscription() {
        assertThat(policy.decide(Optional.empty(), 0, NOW)).isEqualTo(Decision.SEND_NEW);
        assertThat(policy.decide(Optional.empty(), 4, NOW)).isEqualTo(Decision.SEND_NEW);
    }

    @Test
    @DisplayName("같은 이메일의 미확정 신청이 한도에 차면 새 지역 신청에는 보내지 않는다")
    void skipsNewRequestWhenPendingLimitReached() {
        assertThat(policy.decide(Optional.empty(), 5, NOW)).isEqualTo(Decision.SKIP);
    }

    @Test
    @DisplayName("이미 확정된 구독에는 보내지 않는다")
    void skipsConfirmedSubscription() {
        Subscription confirmed = pendingAt(NOW.minus(Duration.ofDays(30))).confirm(NOW.minus(Duration.ofDays(30)));

        assertThat(policy.decide(Optional.of(confirmed), 0, NOW)).isEqualTo(Decision.SKIP);
    }

    @Test
    @DisplayName("재발송 간격 안의 재신청에는 보내지 않고, 간격이 지나면 다시 보낸다")
    void resendsOnlyAfterInterval() {
        Subscription pending = pendingAt(NOW);

        assertThat(policy.decide(Optional.of(pending), 0, NOW.plusSeconds(1))).isEqualTo(Decision.SKIP);
        assertThat(policy.decide(Optional.of(pending), 0, NOW.plus(INTERVAL).minusMillis(1))).isEqualTo(Decision.SKIP);
        assertThat(policy.decide(Optional.of(pending), 0, NOW.plus(INTERVAL))).isEqualTo(Decision.RESEND);
    }

    @Test
    @DisplayName("한 신청에 정해진 횟수만큼 보냈으면 간격이 지나도 보내지 않는다")
    void stopsResendingAfterMaxMails() {
        Instant second = NOW.plus(INTERVAL);
        Instant third = second.plus(INTERVAL);
        Subscription sentThreeTimes = pendingAt(NOW).reissue(HASH, second, TTL).reissue(HASH, third, TTL);

        assertThat(policy.decide(Optional.of(sentThreeTimes), 0, third.plus(Duration.ofHours(2))))
                .isEqualTo(Decision.SKIP);
    }

    @Test
    @DisplayName("발송에 실패해 기록을 되돌린 신청은 간격과 무관하게 바로 다시 보낸다")
    void resendsImmediatelyAfterFailedSend() {
        Subscription failed = pendingAt(NOW).mailNotSent();

        assertThat(policy.decide(Optional.of(failed), 0, NOW.plusSeconds(1))).isEqualTo(Decision.RESEND);
    }

    @Test
    @DisplayName("만료된 신청은 새 신청으로 다시 시작한다. 단 미확정 신청 한도는 그대로 적용된다")
    void restartsExpiredRequest() {
        Subscription expired = pendingAt(NOW.minus(Duration.ofDays(2)));

        assertThat(policy.decide(Optional.of(expired), 0, NOW)).isEqualTo(Decision.RESTART);
        assertThat(policy.decide(Optional.of(expired), 5, NOW)).isEqualTo(Decision.SKIP);
    }

    @Test
    @DisplayName("정책 값이 말이 안 되면 만들 수 없다")
    void rejectsInvalidSettings() {
        assertThatThrownBy(() -> new ConfirmationMailPolicy(Duration.ZERO, INTERVAL, 3, 5))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> new ConfirmationMailPolicy(TTL, INTERVAL, 0, 5))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> new ConfirmationMailPolicy(TTL, INTERVAL, 3, 0))
                .isInstanceOf(DomainException.class);
    }
}
