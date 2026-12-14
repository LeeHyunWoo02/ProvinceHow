package SDD.smash.domain.subscription.infrastructure.mail;

import SDD.smash.domain.subscription.domain.model.ConfirmationMail;
import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.NewPolicyMail;
import SDD.smash.domain.subscription.domain.model.SubscriptionId;
import SDD.smash.domain.subscription.domain.model.SubscriptionToken;
import SDD.smash.domain.subscription.domain.model.UnsubscribeToken;
import SDD.smash.domain.subscription.infrastructure.token.HmacUnsubscribeSigner;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import SDD.smash.global.metrics.MailMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

class SubscriptionMailSenderAdapterTest {

    private static final String BASE_URL = "https://api.example.com";
    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final MailMetrics metrics = new MailMetrics(registry);
    private final SmtpMailClient smtpMailClient = mock(SmtpMailClient.class);

    private SubscriptionMailSenderAdapter adapter(boolean smtpConfigured, String baseUrl, String secret) {
        given(smtpMailClient.isConfigured()).willReturn(smtpConfigured);
        return new SubscriptionMailSenderAdapter(smtpMailClient, new HmacUnsubscribeSigner(secret), baseUrl, metrics);
    }

    private static ConfirmationMail mail() {
        return new ConfirmationMail(EmailAddress.of("user@example.com"), List.of(
                new ConfirmationMail.Region("경상북도 안동시", new SubscriptionToken("c".repeat(43)),
                        new UnsubscribeToken(SubscriptionId.of(12L), "u".repeat(43)),
                        Instant.parse("2026-12-05T03:00:00Z"))));
    }

    @Test
    @DisplayName("설정이 모두 있으면 보낼 수 있고, 확인 메일을 만들어 발송기로 넘긴다")
    void sendsComposedConfirmationWhenConfigured() {
        SubscriptionMailSenderAdapter adapter = adapter(true, BASE_URL, SECRET);

        assertThatCode(adapter::ensureAvailable).doesNotThrowAnyException();
        adapter.sendConfirmation(mail());

        ArgumentCaptor<OutgoingMail> captor = ArgumentCaptor.forClass(OutgoingMail.class);
        then(smtpMailClient).should().send(captor.capture());
        assertThat(captor.getValue().type()).isEqualTo("confirmation");
        assertThat(captor.getValue().text()).contains(BASE_URL + "/api/subscriptions/confirm?token=");
    }

    @Test
    @DisplayName("SMTP·링크 기준 주소·토큰 비밀키 중 하나라도 없으면 건너뜀을 세고 SUBSCRIPTION_MAIL_UNAVAILABLE 다")
    void unavailableWhenAnySettingMissing() {
        assertUnavailable(adapter(false, BASE_URL, SECRET));
        assertUnavailable(adapter(true, "", SECRET));
        assertUnavailable(adapter(true, BASE_URL, ""));

        assertThat(skipped()).isEqualTo(3.0d);
    }

    @Test
    @DisplayName("보낼 수 없는 상태에서는 발송을 시도하지 않는다")
    void doesNotAttemptToSendWhenUnavailable() {
        SubscriptionMailSenderAdapter adapter = adapter(true, "", SECRET);

        assertThatThrownBy(() -> adapter.sendConfirmation(mail())).isInstanceOf(DomainException.class);

        then(smtpMailClient).should(never()).send(any());
    }

    @Test
    @DisplayName("보낼 수 있는지는 예외 없이 참·거짓으로도 묻는다")
    void reportsAvailabilityWithoutThrowing() {
        assertThat(adapter(true, BASE_URL, SECRET).isAvailable()).isTrue();
        assertThat(adapter(false, BASE_URL, SECRET).isAvailable()).isFalse();
        assertThat(skipped()).isZero();
    }

    @Test
    @DisplayName("새 정책 알림을 만들어 발송기로 넘긴다")
    void sendsComposedNewPolicyMail() {
        SubscriptionMailSenderAdapter adapter = adapter(true, BASE_URL, SECRET);

        adapter.sendNewPolicies(newPolicyMail());

        ArgumentCaptor<OutgoingMail> captor = ArgumentCaptor.forClass(OutgoingMail.class);
        then(smtpMailClient).should().send(captor.capture());
        assertThat(captor.getValue().type()).isEqualTo("new_policy");
        assertThat(captor.getValue().text()).contains("청년 월세 지원");
    }

    @Test
    @DisplayName("보낼 수 없는 상태면 새 정책 알림도 보내지 않고 건너뜀을 센다")
    void skipsNewPolicyMailWhenUnavailable() {
        SubscriptionMailSenderAdapter adapter = adapter(false, BASE_URL, SECRET);

        assertThatThrownBy(() -> adapter.sendNewPolicies(newPolicyMail()))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE);

        then(smtpMailClient).should(never()).send(any());
        Counter counter = registry.find("smash.mail.sends")
                .tag("type", "new_policy").tag("outcome", "skipped").counter();
        assertThat(counter).isNotNull();
        assertThat(counter.count()).isEqualTo(1.0d);
    }

    private static NewPolicyMail newPolicyMail() {
        return new NewPolicyMail(EmailAddress.of("user@example.com"), List.of(new NewPolicyMail.Region(
                "경상북도 안동시", List.of(new NewPolicyMail.Policy("청년 월세 지원", "https://example.test/1")),
                new UnsubscribeToken(SubscriptionId.of(12L), "u".repeat(43)))));
    }

    private void assertUnavailable(SubscriptionMailSenderAdapter adapter) {
        assertThatThrownBy(adapter::ensureAvailable)
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE);
    }

    private double skipped() {
        Counter counter = registry.find("smash.mail.sends")
                .tag("type", "confirmation").tag("outcome", "skipped").counter();
        return counter == null ? 0.0d : counter.count();
    }
}
