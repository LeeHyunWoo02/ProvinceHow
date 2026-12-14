package SDD.smash.domain.subscription.application;

import SDD.smash.domain.address.application.AddressQueryService;
import SDD.smash.domain.address.application.dto.RegionCodeView;
import SDD.smash.domain.subscription.application.dto.LinkState;
import SDD.smash.domain.subscription.application.dto.SubscriptionLinkView;
import SDD.smash.domain.subscription.domain.model.ConfirmationMail;
import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.NewPolicyMail;
import SDD.smash.domain.subscription.domain.model.PrivacyConsent;
import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.model.SubscriptionStatus;
import SDD.smash.domain.subscription.domain.port.SubscriptionMailSender;
import SDD.smash.domain.subscription.domain.port.UnsubscribeSigner;
import SDD.smash.domain.subscription.domain.service.ConfirmationMailPolicy;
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
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;

/**
 * 구독 유스케이스 테스트. 저장소는 인메모리 Fake, 메일 발송은 기록만 하는 Fake 로 대체한다.
 * 실제 메일은 보내지 않는다.
 */
class SubscriptionServiceTest {

    private static final Instant START = Instant.parse("2026-12-04T03:00:00Z");
    private static final Duration TTL = Duration.ofHours(24);
    private static final Duration INTERVAL = Duration.ofMinutes(10);
    private static final EmailAddress EMAIL = EmailAddress.of("user@example.com");
    private static final PrivacyConsent CONSENT = PrivacyConsent.of(true);
    private static final SigunguCode ANDONG = SigunguCode.of("47170");
    private static final SigunguCode JEONJU = SigunguCode.of("52110");
    /** 43자 서명 자리를 채우는 고정 접두어 */
    private static final String SIGNATURE_PAD = "s".repeat(33);

    private final InMemorySubscriptionRepository repository = new InMemorySubscriptionRepository();
    private final RecordingMailSender mailSender = new RecordingMailSender();
    private final MutableClock clock = new MutableClock(START);
    private final AddressQueryService addressQueryService = mock(AddressQueryService.class);
    private final UnsubscribeSigner signer =
            subscription -> SIGNATURE_PAD + String.format("%010d", subscription.id().value());

    private SubscriptionService service;

    @BeforeEach
    void setUp() {
        given(addressQueryService.getRegionCode(any())).willReturn(Optional.of(
                new RegionCodeView(SidoCode.of("47"), "경상북도", ANDONG, "안동시")));
        service = new SubscriptionService(addressQueryService, new SubscriptionCommandService(repository),
                mailSender, signer, new ConfirmationMailPolicy(TTL, INTERVAL, 3, 5), clock);
    }

    @Test
    @DisplayName("처음 신청하면 미확정으로 저장하고 확인 메일을 1통 보낸다")
    void storesPendingAndSendsConfirmationMail() {
        service.subscribe(EMAIL, ANDONG, CONSENT);

        assertThat(repository.all()).singleElement().satisfies(subscription -> {
            assertThat(subscription.status()).isEqualTo(SubscriptionStatus.PENDING);
            assertThat(subscription.confirmExpiresAt()).isEqualTo(START.plus(TTL));
        });
        assertThat(mailSender.sent).singleElement().satisfies(mail -> {
            assertThat(mail.to()).isEqualTo(EMAIL);
            assertThat(mail.regionName()).isEqualTo("경상북도 안동시");
            assertThat(mail.expiresAt()).isEqualTo(START.plus(TTL));
        });
    }

    @Test
    @DisplayName("저장소에는 토큰 원문이 아니라 해시만 남는다")
    void storesOnlyTheTokenHash() {
        service.subscribe(EMAIL, ANDONG, CONSENT);

        ConfirmationMail mail = mailSender.sent.get(0);
        Subscription stored = repository.all().get(0);
        assertThat(stored.confirmTokenHash()).isEqualTo(mail.confirmToken().hash());
        assertThat(stored.confirmTokenHash().value()).isNotEqualTo(mail.confirmToken().value());
    }

    @Test
    @DisplayName("존재하지 않는 시군구면 저장도 발송도 하지 않고 ADDRESS_CODE_NOT_FOUND 다")
    void rejectsUnknownSigungu() {
        willThrow(new DomainException(ErrorCode.ADDRESS_CODE_NOT_FOUND, "유효하지 않은 시군구 코드"))
                .given(addressQueryService).checkSigunguExistsOrThrow(ANDONG);

        assertThatThrownBy(() -> service.subscribe(EMAIL, ANDONG, CONSENT))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ADDRESS_CODE_NOT_FOUND);
        assertThat(repository.all()).isEmpty();
        assertThat(mailSender.sent).isEmpty();
    }

    @Test
    @DisplayName("재발송 간격 안의 재신청은 메일을 다시 보내지 않는다")
    void doesNotResendWithinInterval() {
        service.subscribe(EMAIL, ANDONG, CONSENT);
        clock.advance(INTERVAL.minusSeconds(1));

        service.subscribe(EMAIL, ANDONG, CONSENT);

        assertThat(mailSender.sent).hasSize(1);
        assertThat(repository.all()).hasSize(1);
    }

    @Test
    @DisplayName("재발송 간격이 지난 재신청은 새 토큰으로 다시 보내고 이전 링크는 무효가 된다")
    void resendsWithNewTokenAfterInterval() {
        service.subscribe(EMAIL, ANDONG, CONSENT);
        clock.advance(INTERVAL);

        service.subscribe(EMAIL, ANDONG, CONSENT);

        assertThat(mailSender.sent).hasSize(2);
        String oldToken = mailSender.sent.get(0).confirmToken().value();
        String newToken = mailSender.sent.get(1).confirmToken().value();
        assertThat(newToken).isNotEqualTo(oldToken);
        assertThat(service.confirm(oldToken).state()).isEqualTo(LinkState.INVALID);
        assertThat(service.confirm(newToken).state()).isEqualTo(LinkState.DONE);
    }

    @Test
    @DisplayName("같은 신청에는 간격이 지나도 정해진 횟수까지만 보낸다")
    void capsMailsPerRequest() {
        for (int i = 0; i < 6; i++) {
            service.subscribe(EMAIL, ANDONG, CONSENT);
            clock.advance(INTERVAL);
        }

        assertThat(mailSender.sent).hasSize(3);
    }

    @Test
    @DisplayName("한 이메일의 미확정 신청이 한도에 차면 다른 지역 신청에는 보내지 않는다")
    void capsPendingRequestsPerEmail() {
        List<String> codes = List.of("47170", "52110", "11110", "26110", "27110", "28110", "29110");

        codes.forEach(code -> service.subscribe(EMAIL, SigunguCode.of(code), CONSENT));

        assertThat(mailSender.sent).hasSize(5);
        assertThat(repository.all()).hasSize(5);
    }

    @Test
    @DisplayName("이미 확정된 주소가 다시 신청하면 메일을 보내지 않고 구독은 그대로다")
    void doesNotMailConfirmedSubscriber() {
        service.subscribe(EMAIL, ANDONG, CONSENT);
        service.confirm(mailSender.sent.get(0).confirmToken().value());
        clock.advance(Duration.ofDays(30));

        service.subscribe(EMAIL, ANDONG, CONSENT);

        assertThat(mailSender.sent).hasSize(1);
        assertThat(repository.all()).singleElement().matches(Subscription::isConfirmed);
    }

    @Test
    @DisplayName("처음 보는 주소·미확정 주소·확정된 주소의 신청이 모두 같은 방식으로 끝난다")
    void threeSituationsCompleteIdentically() {
        EmailAddress pending = EmailAddress.of("pending@example.com");
        EmailAddress confirmed = EmailAddress.of("confirmed@example.com");
        service.subscribe(pending, ANDONG, CONSENT);
        service.subscribe(confirmed, ANDONG, CONSENT);
        service.confirm(mailSender.sent.get(1).confirmToken().value());

        // 반환값이 없고 예외도 없다 - 호출부(컨트롤러)가 세 경우를 구분할 방법이 없다.
        assertThatCode(() -> service.subscribe(EmailAddress.of("new@example.com"), ANDONG, CONSENT)).doesNotThrowAnyException();
        assertThatCode(() -> service.subscribe(pending, ANDONG, CONSENT)).doesNotThrowAnyException();
        assertThatCode(() -> service.subscribe(confirmed, ANDONG, CONSENT)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("같은 이메일이 여러 지역을 구독할 수 있고 (이메일, 지역)마다 한 건이다")
    void sameEmailCanSubscribeToSeveralRegions() {
        service.subscribe(EMAIL, ANDONG, CONSENT);
        service.subscribe(EMAIL, JEONJU, CONSENT);
        service.subscribe(EmailAddress.of(" USER@Example.com "), ANDONG, CONSENT);

        assertThat(repository.all()).hasSize(2);
        assertThat(mailSender.sent).hasSize(2);
    }

    @Test
    @DisplayName("메일 발송 실패는 SUBSCRIPTION_MAIL_SEND_FAILED 로 전달되고, 바로 다시 신청하면 메일이 나간다")
    void propagatesSendFailureAndAllowsImmediateRetry() {
        mailSender.failNext = true;

        assertThatThrownBy(() -> service.subscribe(EMAIL, ANDONG, CONSENT))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_MAIL_SEND_FAILED);
        assertThat(repository.all()).singleElement().satisfies(subscription -> {
            assertThat(subscription.lastMailSentAt()).isNull();
            assertThat(subscription.confirmMailCount()).isZero();
        });

        // 재발송 간격이 지나지 않았어도 실패한 신청은 다시 보낸다.
        clock.advance(Duration.ofSeconds(5));
        service.subscribe(EMAIL, ANDONG, CONSENT);

        assertThat(mailSender.sent).hasSize(1);
    }

    @Test
    @DisplayName("메일을 보낼 수 없는 상태면 이메일을 저장하지 않고 SUBSCRIPTION_MAIL_UNAVAILABLE 다")
    void storesNothingWhenMailUnavailable() {
        mailSender.available = false;

        assertThatThrownBy(() -> service.subscribe(EMAIL, ANDONG, CONSENT))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE);
        assertThat(repository.all()).isEmpty();
    }

    @Test
    @DisplayName("확정 링크를 여는 것만으로는 확정되지 않고, 확정을 실행해야 확정된다")
    void viewingDoesNotConfirm() {
        service.subscribe(EMAIL, ANDONG, CONSENT);
        String token = mailSender.sent.get(0).confirmToken().value();

        SubscriptionLinkView view = service.viewConfirmation(token);

        assertThat(view.state()).isEqualTo(LinkState.READY);
        assertThat(view.regionName()).isEqualTo("경상북도 안동시");
        assertThat(repository.all()).singleElement().matches(subscription -> !subscription.isConfirmed());

        assertThat(service.confirm(token).state()).isEqualTo(LinkState.DONE);
        assertThat(repository.findConfirmedBy(ANDONG)).hasSize(1);
        // 같은 링크를 다시 열거나 다시 실행해도 결과가 같다.
        assertThat(service.viewConfirmation(token).state()).isEqualTo(LinkState.DONE);
        assertThat(service.confirm(token).state()).isEqualTo(LinkState.DONE);
    }

    @Test
    @DisplayName("미확정 구독은 확정 목록에 나오지 않는다")
    void pendingIsNotListedAsConfirmed() {
        service.subscribe(EMAIL, ANDONG, CONSENT);

        assertThat(repository.findConfirmedBy(ANDONG)).isEmpty();
    }

    @Test
    @DisplayName("만료된 토큰은 확정되지 않는다")
    void expiredTokenDoesNotConfirm() {
        service.subscribe(EMAIL, ANDONG, CONSENT);
        String token = mailSender.sent.get(0).confirmToken().value();
        clock.advance(TTL);

        assertThat(service.viewConfirmation(token).state()).isEqualTo(LinkState.INVALID);
        assertThat(service.confirm(token).state()).isEqualTo(LinkState.INVALID);
        assertThat(repository.findConfirmedBy(ANDONG)).isEmpty();
    }

    @Test
    @DisplayName("형식이 틀리거나 모르는 토큰은 유효하지 않은 링크다")
    void unknownTokenIsInvalid() {
        assertThat(service.confirm(null).state()).isEqualTo(LinkState.INVALID);
        assertThat(service.confirm("garbage").state()).isEqualTo(LinkState.INVALID);
        assertThat(service.confirm("A".repeat(43)).state()).isEqualTo(LinkState.INVALID);
        assertThat(service.unsubscribe(null).state()).isEqualTo(LinkState.INVALID);
        assertThat(service.unsubscribe("1." + "A".repeat(43)).state()).isEqualTo(LinkState.INVALID);
    }

    @Test
    @DisplayName("수신 거부 링크를 여는 것만으로는 해지되지 않고, 실행하면 행이 사라진다")
    void unsubscribeDeletesTheRow() {
        service.subscribe(EMAIL, ANDONG, CONSENT);
        ConfirmationMail mail = mailSender.sent.get(0);
        service.confirm(mail.confirmToken().value());
        String unsubscribeToken = mail.unsubscribeToken().value();

        assertThat(service.viewUnsubscribe(unsubscribeToken).state()).isEqualTo(LinkState.READY);
        assertThat(repository.all()).hasSize(1);

        assertThat(service.unsubscribe(unsubscribeToken).state()).isEqualTo(LinkState.DONE);
        assertThat(repository.all()).isEmpty();
        // 이미 지워진 구독의 링크는 더 이상 유효하지 않다.
        assertThat(service.unsubscribe(unsubscribeToken).state()).isEqualTo(LinkState.INVALID);
    }

    @Test
    @DisplayName("서명이 맞지 않는 수신 거부 토큰으로는 남의 구독을 지울 수 없다")
    void forgedUnsubscribeTokenDoesNothing() {
        service.subscribe(EMAIL, ANDONG, CONSENT);
        long id = repository.all().get(0).id().value();

        assertThat(service.unsubscribe(id + "." + "x".repeat(43)).state()).isEqualTo(LinkState.INVALID);
        assertThat(repository.all()).hasSize(1);
    }

    @Test
    @DisplayName("확정 전에도 수신 거부하면 신청이 지워지고 확정 링크는 무효가 된다")
    void unsubscribingPendingRequestInvalidatesConfirmLink() {
        service.subscribe(EMAIL, ANDONG, CONSENT);
        ConfirmationMail mail = mailSender.sent.get(0);

        service.unsubscribe(mail.unsubscribeToken().value());

        assertThat(repository.all()).isEmpty();
        assertThat(service.confirm(mail.confirmToken().value()).state()).isEqualTo(LinkState.INVALID);
    }

    @Test
    @DisplayName("만료된 미확정 신청만 정리하고 확정된 구독과 유효한 신청은 남긴다")
    void purgesOnlyExpiredPending() {
        service.subscribe(EMAIL, ANDONG, CONSENT);
        service.subscribe(EmailAddress.of("confirmed@example.com"), ANDONG, CONSENT);
        service.confirm(mailSender.sent.get(1).confirmToken().value());
        clock.advance(TTL.minusMinutes(1));
        service.subscribe(EmailAddress.of("late@example.com"), ANDONG, CONSENT);
        clock.advance(Duration.ofMinutes(1));

        int deleted = service.purgeExpired();

        assertThat(deleted).isEqualTo(1);
        assertThat(repository.all()).extracting(subscription -> subscription.email().value())
                .containsExactlyInAnyOrder("confirmed@example.com", "late@example.com");
    }

    @Test
    @DisplayName("만료된 신청을 다시 신청하면 같은 행에서 새로 시작해 메일을 보낸다")
    void restartsExpiredRequestOnResubscribe() {
        service.subscribe(EMAIL, ANDONG, CONSENT);
        clock.advance(TTL.plusHours(1));

        service.subscribe(EMAIL, ANDONG, CONSENT);

        assertThat(mailSender.sent).hasSize(2);
        assertThat(repository.all()).singleElement().satisfies(subscription -> {
            assertThat(subscription.confirmMailCount()).isEqualTo(1);
            assertThat(subscription.isExpired(clock.instant())).isFalse();
        });
    }

    /** 보낸 메일을 기록만 한다. */
    private static class RecordingMailSender implements SubscriptionMailSender {
        final List<ConfirmationMail> sent = new ArrayList<>();
        boolean available = true;
        boolean failNext = false;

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
            if (failNext) {
                failNext = false;
                throw new DomainException(ErrorCode.SUBSCRIPTION_MAIL_SEND_FAILED, "failed");
            }
            sent.add(mail);
        }

        @Override
        public void sendNewPolicies(NewPolicyMail mail) {
            throw new UnsupportedOperationException("구독 신청 테스트는 알림 메일을 보내지 않는다");
        }
    }

    private static class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
