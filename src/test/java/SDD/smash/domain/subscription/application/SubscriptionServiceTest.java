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
import SDD.smash.domain.subscription.domain.model.SubscriptionRegions;
import SDD.smash.domain.subscription.domain.model.SubscriptionStatus;
import SDD.smash.domain.subscription.domain.model.SubscriptionToken;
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

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
    private static final SigunguCode SUNCHEON = SigunguCode.of("46150");
    private static final SigunguCode JEONJU = SigunguCode.of("52110");
    private static final Map<SigunguCode, RegionCodeView> REGIONS = Map.of(
            ANDONG, new RegionCodeView(SidoCode.of("47"), "경상북도", ANDONG, "안동시"),
            SUNCHEON, new RegionCodeView(SidoCode.of("46"), "전라남도", SUNCHEON, "순천시"),
            JEONJU, new RegionCodeView(SidoCode.of("52"), "전북특별자치도", JEONJU, "전주시"));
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
        given(addressQueryService.getRegionCode(any()))
                .willAnswer(invocation -> Optional.ofNullable(REGIONS.get(invocation.<SigunguCode>getArgument(0))));
        service = new SubscriptionService(addressQueryService, new SubscriptionCommandService(repository),
                mailSender, signer, new ConfirmationMailPolicy(TTL, INTERVAL, 3, 5), clock);
    }

    private void subscribe(EmailAddress email, SigunguCode... codes) {
        service.subscribe(email, SubscriptionRegions.of(codes), CONSENT);
    }

    /** n 번째로 보낸 확인 메일의 확정 링크 토큰(묶음 문자열) */
    private String confirmLinkToken(int index) {
        return mailSender.sent.get(index).confirmTokens().value();
    }

    private Subscription stored(SigunguCode code) {
        return repository.findBy(EMAIL, code).orElseThrow();
    }

    // ------------------------------------------------------------------ 신청 (한 지역)

    @Test
    @DisplayName("처음 신청하면 미확정으로 저장하고 확인 메일을 1통 보낸다")
    void storesPendingAndSendsConfirmationMail() {
        subscribe(EMAIL, ANDONG);

        assertThat(repository.all()).singleElement().satisfies(subscription -> {
            assertThat(subscription.status()).isEqualTo(SubscriptionStatus.PENDING);
            assertThat(subscription.confirmExpiresAt()).isEqualTo(START.plus(TTL));
        });
        assertThat(mailSender.sent).singleElement().satisfies(mail -> {
            assertThat(mail.to()).isEqualTo(EMAIL);
            assertThat(mail.regions()).extracting(ConfirmationMail.Region::regionName).containsExactly("경상북도 안동시");
            assertThat(mail.expiresAt()).isEqualTo(START.plus(TTL));
        });
    }

    @Test
    @DisplayName("저장소에는 토큰 원문이 아니라 해시만 남는다")
    void storesOnlyTheTokenHash() {
        subscribe(EMAIL, ANDONG);

        SubscriptionToken token = mailSender.sent.get(0).regions().get(0).confirmToken();
        Subscription stored = repository.all().get(0);
        assertThat(stored.confirmTokenHash()).isEqualTo(token.hash());
        assertThat(stored.confirmTokenHash().value()).isNotEqualTo(token.value());
    }

    @Test
    @DisplayName("존재하지 않는 시군구면 저장도 발송도 하지 않고 ADDRESS_CODE_NOT_FOUND 다")
    void rejectsUnknownSigungu() {
        willThrow(new DomainException(ErrorCode.ADDRESS_CODE_NOT_FOUND, "유효하지 않은 시군구 코드"))
                .given(addressQueryService).checkSigunguExistsOrThrow(ANDONG);

        assertThatThrownBy(() -> subscribe(EMAIL, ANDONG))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ADDRESS_CODE_NOT_FOUND);
        assertThat(repository.all()).isEmpty();
        assertThat(mailSender.sent).isEmpty();
    }

    @Test
    @DisplayName("재발송 간격 안의 재신청은 메일을 다시 보내지 않는다")
    void doesNotResendWithinInterval() {
        subscribe(EMAIL, ANDONG);
        clock.advance(INTERVAL.minusSeconds(1));

        subscribe(EMAIL, ANDONG);

        assertThat(mailSender.sent).hasSize(1);
        assertThat(repository.all()).hasSize(1);
    }

    @Test
    @DisplayName("재발송 간격이 지난 재신청은 새 토큰으로 다시 보내고 이전 링크는 무효가 된다")
    void resendsWithNewTokenAfterInterval() {
        subscribe(EMAIL, ANDONG);
        clock.advance(INTERVAL);

        subscribe(EMAIL, ANDONG);

        assertThat(mailSender.sent).hasSize(2);
        String oldToken = confirmLinkToken(0);
        String newToken = confirmLinkToken(1);
        assertThat(newToken).isNotEqualTo(oldToken);
        assertThat(service.confirm(oldToken).state()).isEqualTo(LinkState.INVALID);
        assertThat(service.confirm(newToken).state()).isEqualTo(LinkState.DONE);
    }

    @Test
    @DisplayName("같은 신청에는 간격이 지나도 정해진 횟수까지만 보낸다")
    void capsMailsPerRequest() {
        for (int i = 0; i < 6; i++) {
            subscribe(EMAIL, ANDONG);
            clock.advance(INTERVAL);
        }

        assertThat(mailSender.sent).hasSize(3);
    }

    @Test
    @DisplayName("한 이메일의 미확정 신청이 한도에 차면 다른 지역 신청에는 보내지 않는다")
    void capsPendingRequestsPerEmail() {
        List<String> codes = List.of("47170", "52110", "11110", "26110", "27110", "28110", "29110");

        codes.forEach(code -> subscribe(EMAIL, SigunguCode.of(code)));

        assertThat(mailSender.sent).hasSize(5);
        assertThat(repository.all()).hasSize(5);
    }

    @Test
    @DisplayName("이미 확정된 주소가 다시 신청하면 메일을 보내지 않고 구독은 그대로다")
    void doesNotMailConfirmedSubscriber() {
        subscribe(EMAIL, ANDONG);
        service.confirm(confirmLinkToken(0));
        clock.advance(Duration.ofDays(30));

        subscribe(EMAIL, ANDONG);

        assertThat(mailSender.sent).hasSize(1);
        assertThat(repository.all()).singleElement().matches(Subscription::isConfirmed);
    }

    @Test
    @DisplayName("처음 보는 주소·미확정 주소·확정된 주소의 신청이 모두 같은 방식으로 끝난다")
    void threeSituationsCompleteIdentically() {
        EmailAddress pending = EmailAddress.of("pending@example.com");
        EmailAddress confirmed = EmailAddress.of("confirmed@example.com");
        subscribe(pending, ANDONG);
        subscribe(confirmed, ANDONG);
        service.confirm(confirmLinkToken(1));

        // 반환값이 없고 예외도 없다 - 호출부(컨트롤러)가 세 경우를 구분할 방법이 없다.
        assertThatCode(() -> subscribe(EmailAddress.of("new@example.com"), ANDONG)).doesNotThrowAnyException();
        assertThatCode(() -> subscribe(pending, ANDONG)).doesNotThrowAnyException();
        assertThatCode(() -> subscribe(confirmed, ANDONG)).doesNotThrowAnyException();
        // 여러 지역에 섞여 있어도 마찬가지다
        assertThatCode(() -> subscribe(confirmed, ANDONG, SUNCHEON)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("같은 이메일이 여러 지역을 구독할 수 있고 (이메일, 지역)마다 한 건이다")
    void sameEmailCanSubscribeToSeveralRegions() {
        subscribe(EMAIL, ANDONG);
        subscribe(EMAIL, JEONJU);
        subscribe(EmailAddress.of(" USER@Example.com "), ANDONG);

        assertThat(repository.all()).hasSize(2);
        assertThat(mailSender.sent).hasSize(2);
    }

    @Test
    @DisplayName("메일 발송 실패는 SUBSCRIPTION_MAIL_SEND_FAILED 로 전달되고, 바로 다시 신청하면 메일이 나간다")
    void propagatesSendFailureAndAllowsImmediateRetry() {
        mailSender.failNext = true;

        assertThatThrownBy(() -> subscribe(EMAIL, ANDONG))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_MAIL_SEND_FAILED);
        assertThat(repository.all()).singleElement().satisfies(subscription -> {
            assertThat(subscription.lastMailSentAt()).isNull();
            assertThat(subscription.confirmMailCount()).isZero();
        });

        // 재발송 간격이 지나지 않았어도 실패한 신청은 다시 보낸다.
        clock.advance(Duration.ofSeconds(5));
        subscribe(EMAIL, ANDONG);

        assertThat(mailSender.sent).hasSize(1);
    }

    @Test
    @DisplayName("메일을 보낼 수 없는 상태면 이메일을 저장하지 않고 SUBSCRIPTION_MAIL_UNAVAILABLE 다")
    void storesNothingWhenMailUnavailable() {
        mailSender.available = false;

        assertThatThrownBy(() -> subscribe(EMAIL, ANDONG, SUNCHEON))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE);
        assertThat(repository.all()).isEmpty();
    }

    // ------------------------------------------------------------------ 신청 (여러 지역)

    @Test
    @DisplayName("여러 지역을 한 번에 신청하면 지역마다 미확정 행을 만들고 확인 메일은 1통이며 확정 링크는 하나다")
    void multiRegionRequestSendsOneMailWithOneConfirmLink() {
        subscribe(EMAIL, ANDONG, SUNCHEON);

        assertThat(repository.all()).hasSize(2).allMatch(subscription -> !subscription.isConfirmed());
        assertThat(mailSender.sent).singleElement().satisfies(mail -> {
            assertThat(mail.regions()).extracting(ConfirmationMail.Region::regionName)
                    .containsExactly("경상북도 안동시", "전라남도 순천시");
            // 지역마다 토큰이 따로 있고 확정 링크는 그 토큰들을 점으로 이은 것이다
            SubscriptionToken andongToken = mail.regions().get(0).confirmToken();
            SubscriptionToken suncheonToken = mail.regions().get(1).confirmToken();
            assertThat(andongToken).isNotEqualTo(suncheonToken);
            assertThat(stored(ANDONG).confirmTokenHash()).isEqualTo(andongToken.hash());
            assertThat(stored(SUNCHEON).confirmTokenHash()).isEqualTo(suncheonToken.hash());
            assertThat(mail.confirmTokens().value()).isEqualTo(andongToken.value() + "." + suncheonToken.value());
            // 신청 취소 링크는 지역마다 있다
            assertThat(mail.regions()).extracting(region -> region.unsubscribeToken().subscriptionId())
                    .containsExactly(stored(ANDONG).id(), stored(SUNCHEON).id());
            assertThat(mail.expiresAt()).isEqualTo(START.plus(TTL));
        });
    }

    @Test
    @DisplayName("같은 지역을 거듭 담아도 한 지역으로 친다")
    void collapsesDuplicateRegions() {
        service.subscribe(EMAIL, SubscriptionRegions.of(ANDONG, ANDONG, SUNCHEON, ANDONG), CONSENT);

        assertThat(repository.all()).hasSize(2);
        assertThat(mailSender.sent).singleElement()
                .satisfies(mail -> assertThat(mail.regions()).hasSize(2));
    }

    @Test
    @DisplayName("없는 지역이 하나라도 섞이면 아무것도 저장·발송하지 않고 ADDRESS_CODE_NOT_FOUND 다(메일 가용성보다 먼저 본다)")
    void rejectsWholeRequestWhenAnyRegionIsUnknown() {
        willThrow(new DomainException(ErrorCode.ADDRESS_CODE_NOT_FOUND, "유효하지 않은 시군구 코드"))
                .given(addressQueryService).checkSigunguExistsOrThrow(SUNCHEON);
        mailSender.available = false;

        assertThatThrownBy(() -> subscribe(EMAIL, ANDONG, SUNCHEON, JEONJU))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ADDRESS_CODE_NOT_FOUND);
        assertThat(repository.all()).isEmpty();
        assertThat(mailSender.sent).isEmpty();
    }

    @Test
    @DisplayName("이미 확정된 지역은 메일에서 조용히 빠지고 나머지 지역만 담긴다")
    void omitsAlreadyConfirmedRegionFromMail() {
        subscribe(EMAIL, ANDONG);
        service.confirm(confirmLinkToken(0));

        subscribe(EMAIL, ANDONG, SUNCHEON);

        assertThat(mailSender.sent).hasSize(2);
        ConfirmationMail second = mailSender.sent.get(1);
        assertThat(second.regions()).extracting(ConfirmationMail.Region::regionName).containsExactly("전라남도 순천시");
        assertThat(second.confirmTokens().tokens()).hasSize(1);
        assertThat(stored(ANDONG).isConfirmed()).isTrue();
    }

    @Test
    @DisplayName("담은 지역이 모두 보낼 대상이 아니면 메일을 보내지 않는다")
    void sendsNothingWhenEveryRegionIsSkipped() {
        subscribe(EMAIL, ANDONG, SUNCHEON);
        service.confirm(confirmLinkToken(0));
        subscribe(EMAIL, JEONJU);

        clock.advance(INTERVAL.minusSeconds(1));
        // 안동·순천은 확정, 전주는 재발송 간격 안
        subscribe(EMAIL, ANDONG, SUNCHEON, JEONJU);

        assertThat(mailSender.sent).hasSize(2);
    }

    @Test
    @DisplayName("발송에 실패하면 이번 신청이 기록한 지역의 발송 기록을 모두 되돌리고, 바로 다시 신청하면 한 통으로 나간다")
    void revertsEveryPreparedRegionOnSendFailure() {
        subscribe(EMAIL, JEONJU);
        service.confirm(confirmLinkToken(0));
        Subscription confirmedBefore = stored(JEONJU);
        mailSender.failNext = true;

        assertThatThrownBy(() -> subscribe(EMAIL, ANDONG, SUNCHEON, JEONJU))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_MAIL_SEND_FAILED);
        assertThat(List.of(stored(ANDONG), stored(SUNCHEON))).allSatisfy(subscription -> {
            assertThat(subscription.lastMailSentAt()).isNull();
            assertThat(subscription.confirmMailCount()).isZero();
        });
        // 메일에 담기지 않은(이미 확정된) 지역은 건드리지 않는다
        assertThat(stored(JEONJU)).usingRecursiveComparison().isEqualTo(confirmedBefore);

        clock.advance(Duration.ofSeconds(5));
        subscribe(EMAIL, ANDONG, SUNCHEON);

        assertThat(mailSender.sent).hasSize(2);
        assertThat(mailSender.sent.get(1).regions()).hasSize(2);
    }

    // ------------------------------------------------------------------ 확정

    @Test
    @DisplayName("확정 링크를 여는 것만으로는 확정되지 않고, 확정을 실행해야 확정된다")
    void viewingDoesNotConfirm() {
        subscribe(EMAIL, ANDONG);
        String token = confirmLinkToken(0);

        SubscriptionLinkView view = service.viewConfirmation(token);

        assertThat(view.state()).isEqualTo(LinkState.READY);
        assertThat(view.regionNames()).containsExactly("경상북도 안동시");
        assertThat(repository.all()).singleElement().matches(subscription -> !subscription.isConfirmed());

        assertThat(service.confirm(token).state()).isEqualTo(LinkState.DONE);
        assertThat(repository.findConfirmedBy(ANDONG)).hasSize(1);
        // 같은 링크를 다시 열거나 다시 실행해도 결과가 같다.
        assertThat(service.viewConfirmation(token).state()).isEqualTo(LinkState.DONE);
        assertThat(service.confirm(token).state()).isEqualTo(LinkState.DONE);
    }

    @Test
    @DisplayName("묶음 확정 링크는 GET 으로 지역을 모두 보여 주기만 하고, POST 로 모두 확정한다(멱등)")
    void bundleLinkConfirmsEveryRegion() {
        subscribe(EMAIL, ANDONG, SUNCHEON);
        String bundle = confirmLinkToken(0);

        SubscriptionLinkView view = service.viewConfirmation(bundle);
        assertThat(view.state()).isEqualTo(LinkState.READY);
        assertThat(view.regionNames()).containsExactly("경상북도 안동시", "전라남도 순천시");
        assertThat(repository.all()).noneMatch(Subscription::isConfirmed);

        SubscriptionLinkView confirmed = service.confirm(bundle);
        assertThat(confirmed.state()).isEqualTo(LinkState.DONE);
        assertThat(confirmed.regionNames()).containsExactly("경상북도 안동시", "전라남도 순천시");
        assertThat(repository.all()).hasSize(2).allMatch(Subscription::isConfirmed);

        assertThat(service.confirm(bundle).regionNames()).containsExactly("경상북도 안동시", "전라남도 순천시");
        assertThat(service.viewConfirmation(bundle).state()).isEqualTo(LinkState.DONE);
    }

    @Test
    @DisplayName("묶음에 만료된 토큰이 섞이면 유효한 지역만 보여 주고 확정한다")
    void bundleSkipsExpiredTokens() {
        subscribe(EMAIL, ANDONG);
        String expired = confirmLinkToken(0);
        clock.advance(TTL.plusMinutes(1));
        subscribe(EMAIL, SUNCHEON);
        String valid = confirmLinkToken(1);
        String bundle = expired + "." + valid;

        SubscriptionLinkView view = service.viewConfirmation(bundle);
        assertThat(view.state()).isEqualTo(LinkState.READY);
        assertThat(view.regionNames()).containsExactly("전라남도 순천시");

        SubscriptionLinkView confirmed = service.confirm(bundle);
        assertThat(confirmed.state()).isEqualTo(LinkState.DONE);
        assertThat(confirmed.regionNames()).containsExactly("전라남도 순천시");
        assertThat(stored(ANDONG).isConfirmed()).isFalse();
        assertThat(stored(SUNCHEON).isConfirmed()).isTrue();
    }

    @Test
    @DisplayName("묶음에 미확정 지역이 하나라도 있으면 READY 이고, 모두 확정됐으면 DONE 이다")
    void bundleStateDependsOnPendingRegions() {
        subscribe(EMAIL, ANDONG);
        String andong = confirmLinkToken(0);
        service.confirm(andong);
        subscribe(EMAIL, SUNCHEON);
        String bundle = andong + "." + confirmLinkToken(1);

        SubscriptionLinkView view = service.viewConfirmation(bundle);
        assertThat(view.state()).isEqualTo(LinkState.READY);
        assertThat(view.regionNames()).containsExactly("경상북도 안동시", "전라남도 순천시");

        service.confirm(bundle);
        assertThat(service.viewConfirmation(bundle).state()).isEqualTo(LinkState.DONE);
    }

    @Test
    @DisplayName("묶음의 조각 하나라도 형식이 틀리거나 조각이 5개를 넘으면 링크 전체가 무효다")
    void malformedOrOversizedBundleIsInvalid() {
        subscribe(EMAIL, ANDONG);
        String valid = confirmLinkToken(0);
        SecureRandom random = new SecureRandom();
        String fourUnknown = String.join(".", SubscriptionToken.issue(random).value(),
                SubscriptionToken.issue(random).value(), SubscriptionToken.issue(random).value(),
                SubscriptionToken.issue(random).value());

        assertThat(service.viewConfirmation(valid + ".garbage").state()).isEqualTo(LinkState.INVALID);
        assertThat(service.confirm(valid + ".garbage").state()).isEqualTo(LinkState.INVALID);
        assertThat(service.confirm(valid + ".").state()).isEqualTo(LinkState.INVALID);
        // 조각 6개 - 형식은 모두 맞고 그중 하나는 유효해도 무효다
        String six = valid + "." + fourUnknown + "." + SubscriptionToken.issue(random).value();
        assertThat(service.viewConfirmation(six).state()).isEqualTo(LinkState.INVALID);
        assertThat(service.confirm(six).state()).isEqualTo(LinkState.INVALID);
        assertThat(stored(ANDONG).isConfirmed()).isFalse();
        // 조각 5개면 모르는 토큰은 건너뛰고 유효한 지역만 다룬다
        assertThat(service.confirm(valid + "." + fourUnknown).regionNames()).containsExactly("경상북도 안동시");
    }

    @Test
    @DisplayName("이미 보낸 단일 토큰 링크도 그대로 동작한다")
    void legacySingleTokenLinkStillWorks() {
        subscribe(EMAIL, ANDONG, SUNCHEON);
        String andongOnly = mailSender.sent.get(0).regions().get(0).confirmToken().value();

        assertThat(service.viewConfirmation(andongOnly).regionNames()).containsExactly("경상북도 안동시");
        assertThat(service.confirm(andongOnly).state()).isEqualTo(LinkState.DONE);
        assertThat(stored(ANDONG).isConfirmed()).isTrue();
        assertThat(stored(SUNCHEON).isConfirmed()).isFalse();
    }

    @Test
    @DisplayName("미확정 구독은 확정 목록에 나오지 않는다")
    void pendingIsNotListedAsConfirmed() {
        subscribe(EMAIL, ANDONG);

        assertThat(repository.findConfirmedBy(ANDONG)).isEmpty();
    }

    @Test
    @DisplayName("만료된 토큰은 확정되지 않는다")
    void expiredTokenDoesNotConfirm() {
        subscribe(EMAIL, ANDONG);
        String token = confirmLinkToken(0);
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
        assertThat(service.confirm("A".repeat(43) + "." + "B".repeat(43)).state()).isEqualTo(LinkState.INVALID);
        assertThat(service.confirm("A".repeat(43)).regionNames()).isEmpty();
        assertThat(service.unsubscribe(null).state()).isEqualTo(LinkState.INVALID);
        assertThat(service.unsubscribe("1." + "A".repeat(43)).state()).isEqualTo(LinkState.INVALID);
    }

    // ------------------------------------------------------------------ 수신 거부

    @Test
    @DisplayName("수신 거부 링크를 여는 것만으로는 해지되지 않고, 실행하면 행이 사라진다")
    void unsubscribeDeletesTheRow() {
        subscribe(EMAIL, ANDONG);
        ConfirmationMail mail = mailSender.sent.get(0);
        service.confirm(mail.confirmTokens().value());
        String unsubscribeToken = mail.regions().get(0).unsubscribeToken().value();

        SubscriptionLinkView view = service.viewUnsubscribe(unsubscribeToken);
        assertThat(view.state()).isEqualTo(LinkState.READY);
        assertThat(view.regionNames()).containsExactly("경상북도 안동시");
        assertThat(repository.all()).hasSize(1);

        assertThat(service.unsubscribe(unsubscribeToken).state()).isEqualTo(LinkState.DONE);
        assertThat(repository.all()).isEmpty();
        // 이미 지워진 구독의 링크는 더 이상 유효하지 않다.
        assertThat(service.unsubscribe(unsubscribeToken).state()).isEqualTo(LinkState.INVALID);
    }

    @Test
    @DisplayName("여러 지역 확인 메일의 신청 취소 링크는 그 지역 신청만 지운다")
    void perRegionUnsubscribeRemovesOnlyThatRegion() {
        subscribe(EMAIL, ANDONG, SUNCHEON);
        ConfirmationMail mail = mailSender.sent.get(0);

        SubscriptionLinkView done = service.unsubscribe(mail.regions().get(1).unsubscribeToken().value());

        assertThat(done.regionNames()).containsExactly("전라남도 순천시");
        assertThat(repository.all()).extracting(Subscription::sigunguCode).containsExactly(ANDONG);
        // 묶음 링크로 확정하면 남은 지역만 확정된다
        assertThat(service.confirm(mail.confirmTokens().value()).regionNames()).containsExactly("경상북도 안동시");
    }

    @Test
    @DisplayName("서명이 맞지 않는 수신 거부 토큰으로는 남의 구독을 지울 수 없다")
    void forgedUnsubscribeTokenDoesNothing() {
        subscribe(EMAIL, ANDONG);
        long id = repository.all().get(0).id().value();

        assertThat(service.unsubscribe(id + "." + "x".repeat(43)).state()).isEqualTo(LinkState.INVALID);
        assertThat(repository.all()).hasSize(1);
    }

    @Test
    @DisplayName("확정 전에도 수신 거부하면 신청이 지워지고 확정 링크는 무효가 된다")
    void unsubscribingPendingRequestInvalidatesConfirmLink() {
        subscribe(EMAIL, ANDONG);
        ConfirmationMail mail = mailSender.sent.get(0);

        service.unsubscribe(mail.regions().get(0).unsubscribeToken().value());

        assertThat(repository.all()).isEmpty();
        assertThat(service.confirm(mail.confirmTokens().value()).state()).isEqualTo(LinkState.INVALID);
    }

    // ------------------------------------------------------------------ 정리

    @Test
    @DisplayName("만료된 미확정 신청만 정리하고 확정된 구독과 유효한 신청은 남긴다")
    void purgesOnlyExpiredPending() {
        subscribe(EMAIL, ANDONG);
        subscribe(EmailAddress.of("confirmed@example.com"), ANDONG);
        service.confirm(confirmLinkToken(1));
        clock.advance(TTL.minusMinutes(1));
        subscribe(EmailAddress.of("late@example.com"), ANDONG);
        clock.advance(Duration.ofMinutes(1));

        int deleted = service.purgeExpired();

        assertThat(deleted).isEqualTo(1);
        assertThat(repository.all()).extracting(subscription -> subscription.email().value())
                .containsExactlyInAnyOrder("confirmed@example.com", "late@example.com");
    }

    @Test
    @DisplayName("만료된 신청을 다시 신청하면 같은 행에서 새로 시작해 메일을 보낸다")
    void restartsExpiredRequestOnResubscribe() {
        subscribe(EMAIL, ANDONG);
        clock.advance(TTL.plusHours(1));

        subscribe(EMAIL, ANDONG);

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
