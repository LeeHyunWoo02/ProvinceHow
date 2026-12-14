package SDD.smash.domain.subscription.application;

import SDD.smash.domain.address.application.AddressQueryService;
import SDD.smash.domain.subscription.application.dto.LinkState;
import SDD.smash.domain.subscription.application.dto.SubscriptionLinkView;
import SDD.smash.domain.subscription.domain.model.ConfirmationMail;
import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.PrivacyConsent;
import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.model.SubscriptionRegions;
import SDD.smash.domain.subscription.domain.model.SubscriptionToken;
import SDD.smash.domain.subscription.domain.model.SubscriptionTokenBundle;
import SDD.smash.domain.subscription.domain.model.UnsubscribeToken;
import SDD.smash.domain.subscription.domain.port.SubscriptionMailSender;
import SDD.smash.domain.subscription.domain.port.UnsubscribeSigner;
import SDD.smash.domain.subscription.domain.service.ConfirmationMailPolicy;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.exception.DomainException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 관심 지역 구독 유스케이스: 신청 → 확인 메일 → 확정, 그리고 수신 거부.
 *
 * <p>이 클래스에는 트랜잭션이 없다. DB 변경은 {@link SubscriptionCommandService} 가 짧게 끝내고,
 * 메일 발송은 그 바깥에서 한다. 발송은 재시도하지 않는다.
 *
 * <p>신청 응답으로 "이미 구독 중인 주소인지"가 드러나지 않도록, 메일을 보냈든 보내지 않았든
 * {@link #subscribe} 는 같은 방식으로 끝난다.
 */
@Service
@Slf4j
public class SubscriptionService {

    private final AddressQueryService addressQueryService;
    private final SubscriptionCommandService subscriptionCommandService;
    private final SubscriptionMailSender subscriptionMailSender;
    private final UnsubscribeSigner unsubscribeSigner;
    private final ConfirmationMailPolicy policy;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    public SubscriptionService(AddressQueryService addressQueryService,
                               SubscriptionCommandService subscriptionCommandService,
                               SubscriptionMailSender subscriptionMailSender,
                               UnsubscribeSigner unsubscribeSigner,
                               @Value("${subscription.confirm-token-ttl}") Duration confirmTokenTtl,
                               @Value("${subscription.resend-interval}") Duration resendInterval,
                               @Value("${subscription.max-confirm-mails}") int maxConfirmMails,
                               @Value("${subscription.max-pending-per-email}") int maxPendingPerEmail) {
        this(addressQueryService, subscriptionCommandService, subscriptionMailSender, unsubscribeSigner,
                new ConfirmationMailPolicy(confirmTokenTtl, resendInterval, maxConfirmMails, maxPendingPerEmail),
                Clock.systemUTC());
    }

    /** 테스트에서 고정 {@link Clock} 과 정책을 넣기 위한 생성자. */
    public SubscriptionService(AddressQueryService addressQueryService,
                               SubscriptionCommandService subscriptionCommandService,
                               SubscriptionMailSender subscriptionMailSender,
                               UnsubscribeSigner unsubscribeSigner,
                               ConfirmationMailPolicy policy, Clock clock) {
        this.addressQueryService = addressQueryService;
        this.subscriptionCommandService = subscriptionCommandService;
        this.subscriptionMailSender = subscriptionMailSender;
        this.unsubscribeSigner = unsubscribeSigner;
        this.policy = policy;
        this.clock = clock;
    }

    /**
     * 구독을 신청한다. 지역마다 미확정으로 저장하고, 확인이 필요한 지역을 모아 확인 메일 <b>한 통</b>을 보낸다.
     *
     * <p>지역마다 따로 판단한다({@link ConfirmationMailPolicy}). 이미 확정된 지역, 재발송 간격 안의 재신청 등은
     * 메일에서 조용히 빠지고, 보낼 지역이 하나도 없으면 메일을 보내지 않는다. 어느 경우든 같은 방식으로 끝난다.
     *
     * <p>지역이 하나라도 없으면 아무것도 저장하지 않고 {@code ADDRESS_CODE_NOT_FOUND} 를 던진다.
     * 메일을 보낼 수 없거나 발송에 실패하면 {@code DomainException} 을 던진다. 발송에 실패하면 이번 신청이
     * 남긴 발송 기록을 모두 되돌린다.
     *
     * @param consent 개인정보 수집·이용 동의. 동의했을 때만 만들어지는 값이라, 이 인자를 요구하는 것으로
     *                동의 없는 신청을 막는다(저장하지는 않는다)
     */
    public void subscribe(EmailAddress email, SubscriptionRegions regions, PrivacyConsent consent) {
        Objects.requireNonNull(consent, "구독 신청에는 개인정보 수집·이용 동의가 필요하다");
        // 저장하기 전에 모두 확인한다 - 없는 지역이 섞여 있으면 어느 지역도 저장하지 않는다.
        regions.codes().forEach(addressQueryService::checkSigunguExistsOrThrow);
        // 보낼 수 없는 상태면 이메일을 저장하지 않고 바로 알린다.
        subscriptionMailSender.ensureAvailable();

        Instant now = clock.instant();
        List<PreparedRegion> prepared = new ArrayList<>();
        for (SigunguCode sigunguCode : regions.codes()) {
            // 지역마다 토큰을 따로 낸다. 확정 링크는 이 토큰들을 이어 붙인 묶음이다.
            SubscriptionToken confirmToken = SubscriptionToken.issue(secureRandom);
            subscriptionCommandService.prepareConfirmation(email, sigunguCode, confirmToken.hash(), now, policy)
                    .ifPresent(subscription -> prepared.add(new PreparedRegion(subscription, confirmToken)));
        }
        if (prepared.isEmpty()) {
            log.info("[subscription] 신청 접수 - 확인 메일 생략 sigungu={}", sigunguValues(regions.codes()));
            return;
        }

        ConfirmationMail mail = new ConfirmationMail(email, prepared.stream().map(this::mailRegion).toList());
        try {
            subscriptionMailSender.sendConfirmation(mail);
        } catch (DomainException e) {
            // 메일이 나가지 않았는데 재발송 간격에 묶이면 다시 신청해도 메일이 오지 않는다.
            prepared.forEach(region -> subscriptionCommandService.revertConfirmationMail(
                    region.subscription().id(), region.confirmToken().hash()));
            throw e;
        }
        log.info("[subscription] 확인 메일 발송 ids={}, sigungu={}, skipped={}",
                prepared.stream().map(region -> region.subscription().id().value()).toList(),
                sigunguValues(prepared.stream().map(region -> region.subscription().sigunguCode()).toList()),
                regions.size() - prepared.size());
    }

    /**
     * 확정 링크를 열었을 때 보여줄 상태. 아무것도 바꾸지 않는다.
     *
     * <p>링크의 토큰 중 유효한(있고 만료되지 않은) 것만 본다. 하나라도 미확정이면 READY,
     * 모두 이미 확정됐으면 DONE, 유효한 것이 없으면 INVALID 다.
     */
    public SubscriptionLinkView viewConfirmation(String rawToken) {
        Instant now = clock.instant();
        List<Subscription> valid = confirmTokensOf(rawToken).stream()
                .map(token -> subscriptionCommandService.findByConfirmToken(token.hash()))
                .flatMap(Optional::stream)
                .filter(subscription -> !subscription.isExpired(now))
                .toList();
        if (valid.isEmpty()) {
            return SubscriptionLinkView.invalid();
        }
        LinkState state = valid.stream().allMatch(Subscription::isConfirmed) ? LinkState.DONE : LinkState.READY;
        return view(state, valid);
    }

    /**
     * 링크에 실린 지역 구독을 모두 확정한다. 지역마다 짧은 트랜잭션으로 따로 확정하며,
     * 없거나 만료된 토큰은 건너뛴다. 같은 링크로 여러 번 불러도 결과가 같다.
     */
    public SubscriptionLinkView confirm(String rawToken) {
        Instant now = clock.instant();
        List<Subscription> confirmed = confirmTokensOf(rawToken).stream()
                .map(token -> subscriptionCommandService.confirm(token.hash(), now))
                .flatMap(Optional::stream)
                .toList();
        if (confirmed.isEmpty()) {
            return SubscriptionLinkView.invalid();
        }
        confirmed.forEach(subscription -> log.info("[subscription] 구독 확정 id={}, sigungu={}",
                subscription.id().value(), subscription.sigunguCode().value()));
        return view(LinkState.DONE, confirmed);
    }

    /** 수신 거부 링크를 열었을 때 보여줄 상태. 아무것도 바꾸지 않는다. */
    public SubscriptionLinkView viewUnsubscribe(String rawToken) {
        return findByUnsubscribeToken(rawToken)
                .map(subscription -> view(LinkState.READY, List.of(subscription)))
                .orElseGet(SubscriptionLinkView::invalid);
    }

    /** 수신을 거부한다. 구독 행을 지운다(미확정 신청도 지운다). */
    public SubscriptionLinkView unsubscribe(String rawToken) {
        Optional<Subscription> target = findByUnsubscribeToken(rawToken);
        if (target.isEmpty() || !subscriptionCommandService.delete(target.get().id())) {
            return SubscriptionLinkView.invalid();
        }
        Subscription subscription = target.get();
        log.info("[subscription] 수신 거부 id={}, sigungu={}",
                subscription.id().value(), subscription.sigunguCode().value());
        return view(LinkState.DONE, List.of(subscription));
    }

    /** 확정하지 않은 채 유효 기간이 지난 신청을 지운다. */
    public int purgeExpired() {
        int deleted = subscriptionCommandService.deleteExpiredPending(clock.instant());
        if (deleted > 0) {
            log.info("[subscription] 만료된 미확정 신청 정리 deleted={}", deleted);
        }
        return deleted;
    }

    private Optional<Subscription> findByUnsubscribeToken(String rawToken) {
        Optional<UnsubscribeToken> token = UnsubscribeToken.parse(rawToken);
        return token
                .flatMap(parsed -> subscriptionCommandService.findById(parsed.subscriptionId()))
                .filter(subscription -> token.get().matches(unsubscribeSigner.sign(subscription)));
    }

    /** 확정 링크의 토큰들. 형식이 틀린 링크는 토큰이 없는 것으로 본다. */
    private static List<SubscriptionToken> confirmTokensOf(String rawToken) {
        return SubscriptionTokenBundle.parse(rawToken)
                .map(SubscriptionTokenBundle::tokens)
                .orElse(List.of());
    }

    private ConfirmationMail.Region mailRegion(PreparedRegion region) {
        Subscription subscription = region.subscription();
        return new ConfirmationMail.Region(regionName(subscription.sigunguCode()), region.confirmToken(),
                unsubscribeTokenOf(subscription), subscription.confirmExpiresAt());
    }

    private UnsubscribeToken unsubscribeTokenOf(Subscription subscription) {
        return new UnsubscribeToken(subscription.id(), unsubscribeSigner.sign(subscription));
    }

    private SubscriptionLinkView view(LinkState state, List<Subscription> subscriptions) {
        return new SubscriptionLinkView(state,
                subscriptions.stream().map(subscription -> regionName(subscription.sigunguCode())).toList());
    }

    private static List<String> sigunguValues(List<SigunguCode> codes) {
        return codes.stream().map(SigunguCode::value).toList();
    }

    /** "경상북도 안동시" 형태. 이름을 찾지 못하면 코드를 그대로 쓴다. */
    private String regionName(SigunguCode sigunguCode) {
        return addressQueryService.getRegionCode(sigunguCode)
                .map(region -> region.sidoName() + " " + region.sigunguName())
                .orElse(sigunguCode.value());
    }

    /** 이번 신청에서 확인 메일을 보내기로 기록한 지역과, 그 지역에 낸 확인 토큰(원문). */
    private record PreparedRegion(Subscription subscription, SubscriptionToken confirmToken) {
    }
}
