package SDD.smash.domain.subscription.application;

import SDD.smash.domain.address.application.AddressQueryService;
import SDD.smash.domain.address.application.dto.RegionCodeView;
import SDD.smash.domain.subscription.domain.model.ConfirmationMail;
import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.NewPolicyMail;
import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.model.TokenHash;
import SDD.smash.domain.subscription.domain.port.SubscriptionMailSender;
import SDD.smash.domain.subscription.domain.port.UnsubscribeSigner;
import SDD.smash.domain.support.application.SupportQueryService;
import SDD.smash.domain.support.application.dto.NewSupportPolicyView;
import SDD.smash.global.domain.model.SidoCode;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

/**
 * 새 정책 알림 유스케이스. 저장소는 인메모리 Fake, 메일 발송은 기록만 하는 Fake, support 는 목이다.
 * 실제 메일은 보내지 않는다.
 */
class NewPolicyNotificationServiceTest {

    private static final Instant CONFIRMED_AT = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-11T00:00:00Z");
    private static final SigunguCode ANDONG = SigunguCode.of("47170");
    private static final SigunguCode JEONJU = SigunguCode.of("52110");
    private static final EmailAddress ALICE = EmailAddress.of("alice@example.com");
    private static final EmailAddress BOB = EmailAddress.of("bob@example.com");
    private static final String SIGNATURE_PAD = "s".repeat(33);

    private static final NewSupportPolicyView RENT =
            new NewSupportPolicyView("P-1", "청년 월세 지원", "https://example.test/1");
    private static final NewSupportPolicyView LOAN =
            new NewSupportPolicyView("P-2", "청년 전세 대출", "https://example.test/2");

    private final InMemorySubscriptionRepository repository = new InMemorySubscriptionRepository();
    private final RecordingMailSender mailSender = new RecordingMailSender();
    private final SupportQueryService supportQueryService = mock(SupportQueryService.class);
    private final AddressQueryService addressQueryService = mock(AddressQueryService.class);
    private final UnsubscribeSigner signer =
            subscription -> SIGNATURE_PAD + String.format("%010d", subscription.id().value());

    private NewPolicyNotificationService service;

    @BeforeEach
    void setUp() {
        given(addressQueryService.getRegionCode(ANDONG)).willReturn(Optional.of(
                new RegionCodeView(SidoCode.of("47"), "경상북도", ANDONG, "안동시")));
        given(addressQueryService.getRegionCode(JEONJU)).willReturn(Optional.of(
                new RegionCodeView(SidoCode.of("52"), "전북특별자치도", JEONJU, "전주시")));
        given(supportQueryService.getNewPolicies(any(), any(), any())).willReturn(List.of());
        service = new NewPolicyNotificationService(supportQueryService, addressQueryService,
                new SubscriptionCommandService(repository), mailSender, signer, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("한 이메일이 구독한 지역 중 새 정책이 있는 지역만 모아 메일 한 통으로 보낸다")
    void sendsOneMailPerEmailWithRegionsThatHaveNewPolicies() {
        // given — alice 는 안동·전주를 구독했고, 둘 다 새 정책이 있다
        confirmed(ALICE, ANDONG);
        confirmed(ALICE, JEONJU);
        given(supportQueryService.getNewPolicies(ANDONG, CONFIRMED_AT, NOW)).willReturn(List.of(RENT));
        given(supportQueryService.getNewPolicies(JEONJU, CONFIRMED_AT, NOW)).willReturn(List.of(RENT, LOAN));

        // when
        service.notifyNewPolicies();

        // then
        assertThat(mailSender.sent).singleElement().satisfies(mail -> {
            assertThat(mail.to()).isEqualTo(ALICE);
            assertThat(mail.regions()).extracting(NewPolicyMail.Region::regionName)
                    .containsExactly("경상북도 안동시", "전북특별자치도 전주시");
            assertThat(mail.regions().get(1).policies()).containsExactly(
                    new NewPolicyMail.Policy("청년 월세 지원", "https://example.test/1"),
                    new NewPolicyMail.Policy("청년 전세 대출", "https://example.test/2"));
            assertThat(mail.policyCount()).isEqualTo(3);
        });
    }

    @Test
    @DisplayName("지역마다 그 지역 구독만 해지하는 수신 거부 토큰이 실린다")
    void carriesPerRegionUnsubscribeToken() {
        // given
        Subscription andong = confirmed(ALICE, ANDONG);
        Subscription jeonju = confirmed(ALICE, JEONJU);
        given(supportQueryService.getNewPolicies(any(), eq(CONFIRMED_AT), eq(NOW))).willReturn(List.of(RENT));

        // when
        service.notifyNewPolicies();

        // then
        List<NewPolicyMail.Region> regions = mailSender.sent.get(0).regions();
        assertThat(regions.get(0).unsubscribeToken().subscriptionId()).isEqualTo(andong.id());
        assertThat(regions.get(1).unsubscribeToken().subscriptionId()).isEqualTo(jeonju.id());
        assertThat(regions.get(0).unsubscribeToken().signature()).isEqualTo(signer.sign(andong));
    }

    @Test
    @DisplayName("보내는 데 성공하면 메일에 담긴 지역만 기준 시각이 지금으로 옮겨 간다")
    void advancesCursorOnlyForRegionsIncludedInSentMail() {
        // given — 안동만 새 정책이 있다
        Subscription andong = confirmed(ALICE, ANDONG);
        Subscription jeonju = confirmed(ALICE, JEONJU);
        given(supportQueryService.getNewPolicies(ANDONG, CONFIRMED_AT, NOW)).willReturn(List.of(RENT));

        // when
        service.notifyNewPolicies();

        // then
        assertThat(mailSender.sent).singleElement()
                .satisfies(mail -> assertThat(mail.regions()).hasSize(1));
        assertThat(stored(andong).newPoliciesSince()).isEqualTo(NOW);
        assertThat(stored(jeonju).newPoliciesSince()).isEqualTo(CONFIRMED_AT);
    }

    @Test
    @DisplayName("이미 알림을 보낸 구독은 마지막 알림 이후의 정책만 묻는다")
    void asksOnlySinceLastNotification() {
        // given
        Instant lastSent = Instant.parse("2026-12-10T00:00:00Z");
        Subscription andong = confirmed(ALICE, ANDONG);
        repository.update(stored(andong).notified(lastSent));

        // when
        service.notifyNewPolicies();

        // then
        then(supportQueryService).should().getNewPolicies(ANDONG, lastSent, NOW);
    }

    @Test
    @DisplayName("새 정책이 없으면 메일을 보내지 않고 기준 시각도 그대로다")
    void sendsNothingWhenNoNewPolicy() {
        // given
        Subscription andong = confirmed(ALICE, ANDONG);

        // when
        service.notifyNewPolicies();

        // then
        assertThat(mailSender.sent).isEmpty();
        assertThat(stored(andong).notifiedUntil()).isNull();
    }

    @Test
    @DisplayName("발송에 실패하면 기준 시각을 옮기지 않아 다음 알림에 같은 정책이 다시 담기고, 다른 수신자는 계속 받는다")
    void keepsCursorOnFailureAndContinuesWithOthers() {
        // given — alice 에게 보내는 메일만 실패한다
        Subscription alice = confirmed(ALICE, ANDONG);
        Subscription bob = confirmed(BOB, ANDONG);
        given(supportQueryService.getNewPolicies(ANDONG, CONFIRMED_AT, NOW)).willReturn(List.of(RENT));
        mailSender.failFor.add(ALICE);

        // when
        service.notifyNewPolicies();

        // then
        assertThat(mailSender.sent).extracting(NewPolicyMail::to).containsExactly(BOB);
        assertThat(stored(alice).newPoliciesSince()).isEqualTo(CONFIRMED_AT);
        assertThat(stored(bob).newPoliciesSince()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("미확정 신청은 알림 대상이 아니다")
    void ignoresPendingRequests() {
        // given
        repository.saveIfAbsent(Subscription.request(ALICE, ANDONG, hash(ALICE, ANDONG), CONFIRMED_AT,
                Duration.ofHours(24)));

        // when
        service.notifyNewPolicies();

        // then
        then(supportQueryService).should(never()).getNewPolicies(any(), any(), any());
        assertThat(mailSender.sent).isEmpty();
    }

    @Test
    @DisplayName("메일을 보낼 수 없는 상태면 아무것도 묻지 않고 끝난다")
    void doesNothingWhenMailUnavailable() {
        // given
        Subscription andong = confirmed(ALICE, ANDONG);
        mailSender.available = false;

        // when
        service.notifyNewPolicies();

        // then
        then(supportQueryService).shouldHaveNoInteractions();
        assertThat(stored(andong).notifiedUntil()).isNull();
    }

    @Test
    @DisplayName("지역 이름을 찾지 못하면 시군구 코드를 그대로 쓴다")
    void fallsBackToCodeWhenRegionNameMissing() {
        // given
        SigunguCode unknown = SigunguCode.of("99999");
        given(addressQueryService.getRegionCode(unknown)).willReturn(Optional.empty());
        confirmed(ALICE, unknown);
        given(supportQueryService.getNewPolicies(unknown, CONFIRMED_AT, NOW)).willReturn(List.of(RENT));

        // when
        service.notifyNewPolicies();

        // then
        assertThat(mailSender.sent.get(0).regions().get(0).regionName()).isEqualTo("99999");
    }

    // ------------------------------------------------------------------ 보조

    private Subscription confirmed(EmailAddress email, SigunguCode sigunguCode) {
        repository.saveIfAbsent(Subscription.request(email, sigunguCode, hash(email, sigunguCode),
                CONFIRMED_AT.minusSeconds(60), Duration.ofHours(24)));
        Subscription saved = repository.findBy(email, sigunguCode).orElseThrow();
        Subscription confirmed = saved.confirm(CONFIRMED_AT);
        repository.update(confirmed);
        return confirmed;
    }

    private Subscription stored(Subscription subscription) {
        return repository.findBy(subscription.id()).orElseThrow();
    }

    /** 구독마다 다른 64자 해시. */
    private static TokenHash hash(EmailAddress email, SigunguCode sigunguCode) {
        String seed = Integer.toHexString((email.value() + sigunguCode.value()).hashCode());
        return TokenHash.of((seed + "0".repeat(64)).substring(0, 64));
    }

    /** 보낸 알림 메일을 기록만 한다. */
    private static class RecordingMailSender implements SubscriptionMailSender {
        final List<NewPolicyMail> sent = new ArrayList<>();
        final Set<EmailAddress> failFor = new HashSet<>();
        boolean available = true;

        @Override
        public void ensureAvailable() {
            if (!available) {
                throw new DomainException(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE, "unavailable");
            }
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public void sendConfirmation(ConfirmationMail mail) {
            throw new UnsupportedOperationException("알림 테스트는 확인 메일을 보내지 않는다");
        }

        @Override
        public void sendNewPolicies(NewPolicyMail mail) {
            if (failFor.contains(mail.to())) {
                throw new DomainException(ErrorCode.SUBSCRIPTION_MAIL_SEND_FAILED, "failed");
            }
            sent.add(mail);
        }
    }
}
