package SDD.smash.domain.subscription.application;

import SDD.smash.domain.address.application.AddressQueryService;
import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.NewPolicyMail;
import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.model.SubscriptionId;
import SDD.smash.domain.subscription.domain.model.UnsubscribeToken;
import SDD.smash.domain.subscription.domain.port.SubscriptionMailSender;
import SDD.smash.domain.subscription.domain.port.UnsubscribeSigner;
import SDD.smash.domain.support.application.SupportQueryService;
import SDD.smash.domain.support.application.dto.NewSupportPolicyView;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.exception.DomainException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 새 청년정책 알림 유스케이스. 확정된 구독자에게 구독 지역의 새 정책을 메일로 알린다.
 *
 * <p>새 정책은 구독의 기준 시각({@link Subscription#newPoliciesSince()}) 이후 support 에 <b>처음 수집된</b>
 * 정책이다. 첫 수집 기록은 support 가 남기고, 여기서는 {@link SupportQueryService} 에 묻기만 한다
 * (support 가 구독을 알게 되면 컨텍스트 의존이 거꾸로 선다).
 *
 * <ul>
 *   <li><b>이메일당 한 통</b> — 한 이메일이 구독한 지역 중 새 정책이 있는 지역을 모아 한 통으로 보낸다.</li>
 *   <li><b>실패하면 다음 알림 때 다시</b> — 발송에 실패하면 재시도하지 않고 기준 시각도 옮기지 않는다.
 *       다음 알림에 같은 정책이 다시 담긴다. 발송에 성공한 메일에 담긴 지역만 기준 시각을 이번 실행 시각으로
 *       옮긴다.</li>
 * </ul>
 *
 * <p>트랜잭션이 없다. DB 변경은 {@link SubscriptionCommandService} 가 구독 하나씩 짧게 끝내고,
 * 정책 조회(Redis)와 메일 발송(SMTP)은 그 밖에서 한다.
 */
@Service
@Slf4j
public class NewPolicyNotificationService {

    private final SupportQueryService supportQueryService;
    private final AddressQueryService addressQueryService;
    private final SubscriptionCommandService subscriptionCommandService;
    private final SubscriptionMailSender subscriptionMailSender;
    private final UnsubscribeSigner unsubscribeSigner;
    private final Clock clock;

    @Autowired
    public NewPolicyNotificationService(SupportQueryService supportQueryService,
                                        AddressQueryService addressQueryService,
                                        SubscriptionCommandService subscriptionCommandService,
                                        SubscriptionMailSender subscriptionMailSender,
                                        UnsubscribeSigner unsubscribeSigner) {
        this(supportQueryService, addressQueryService, subscriptionCommandService, subscriptionMailSender,
                unsubscribeSigner, Clock.systemUTC());
    }

    /** 테스트에서 고정 {@link Clock} 을 넣기 위한 생성자. */
    public NewPolicyNotificationService(SupportQueryService supportQueryService,
                                        AddressQueryService addressQueryService,
                                        SubscriptionCommandService subscriptionCommandService,
                                        SubscriptionMailSender subscriptionMailSender,
                                        UnsubscribeSigner unsubscribeSigner,
                                        Clock clock) {
        this.supportQueryService = supportQueryService;
        this.addressQueryService = addressQueryService;
        this.subscriptionCommandService = subscriptionCommandService;
        this.subscriptionMailSender = subscriptionMailSender;
        this.unsubscribeSigner = unsubscribeSigner;
        this.clock = clock;
    }

    /**
     * 새 정책이 있는 구독자에게 알림 메일을 보낸다. 메일을 보낼 수 없는 상태면 아무것도 하지 않는다
     * (기준 시각이 그대로라 설정을 채운 뒤의 알림에 그동안의 정책이 담긴다).
     */
    public void notifyNewPolicies() {
        if (!subscriptionMailSender.isAvailable()) {
            log.warn("[subscription] 새 정책 알림 건너뜀 - 메일 발송 설정이 없다");
            return;
        }
        Instant until = clock.instant();

        Map<EmailAddress, List<Subscription>> byEmail = new LinkedHashMap<>();
        for (Subscription subscription : subscriptionCommandService.findAllConfirmed()) {
            byEmail.computeIfAbsent(subscription.email(), email -> new ArrayList<>()).add(subscription);
        }

        Map<SigunguCode, String> regionNames = new HashMap<>();
        int sent = 0;
        int failed = 0;
        int policies = 0;
        for (Map.Entry<EmailAddress, List<Subscription>> entry : byEmail.entrySet()) {
            List<NewPolicyMail.Region> regions = new ArrayList<>();
            List<SubscriptionId> included = new ArrayList<>();
            for (Subscription subscription : entry.getValue()) {
                List<NewSupportPolicyView> found = supportQueryService.getNewPolicies(
                        subscription.sigunguCode(), subscription.newPoliciesSince(), until);
                if (found.isEmpty()) {
                    continue;
                }
                regions.add(new NewPolicyMail.Region(regionName(subscription.sigunguCode(), regionNames),
                        toPolicies(found), unsubscribeTokenOf(subscription)));
                included.add(subscription.id());
            }
            if (regions.isEmpty()) {
                continue;
            }

            NewPolicyMail mail = new NewPolicyMail(entry.getKey(), regions);
            try {
                subscriptionMailSender.sendNewPolicies(mail);
            } catch (DomainException e) {
                // 사유는 발송 어댑터가 남겼다. 기준 시각을 옮기지 않아 다음 알림에 같은 정책이 다시 담긴다.
                failed++;
                continue;
            }
            included.forEach(id -> subscriptionCommandService.markNotified(id, until));
            sent++;
            policies += mail.policyCount();
        }

        log.info("[subscription] 새 정책 알림 완료 recipients={}, sent={}, failed={}, policies={}",
                byEmail.size(), sent, failed, policies);
    }

    private List<NewPolicyMail.Policy> toPolicies(List<NewSupportPolicyView> found) {
        return found.stream()
                .map(policy -> new NewPolicyMail.Policy(policy.name(), policy.applyUrl()))
                .toList();
    }

    private UnsubscribeToken unsubscribeTokenOf(Subscription subscription) {
        return new UnsubscribeToken(subscription.id(), unsubscribeSigner.sign(subscription));
    }

    /** "경상북도 안동시" 형태. 이름을 찾지 못하면 코드를 그대로 쓴다. 한 번 실행하는 동안 지역마다 한 번만 찾는다. */
    private String regionName(SigunguCode sigunguCode, Map<SigunguCode, String> cache) {
        return cache.computeIfAbsent(sigunguCode, code -> addressQueryService.getRegionCode(code)
                .map(region -> region.sidoName() + " " + region.sigunguName())
                .orElse(code.value()));
    }
}
