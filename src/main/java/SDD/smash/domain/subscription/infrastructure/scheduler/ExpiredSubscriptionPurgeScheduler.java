package SDD.smash.domain.subscription.infrastructure.scheduler;

import SDD.smash.domain.subscription.application.SubscriptionService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 확정하지 않은 채 유효 기간이 지난 구독 신청을 주기적으로 지운다.
 * 확인되지 않은 이메일을 남겨 두지 않기 위해서다. DB 만 다루고 외부 호출은 없다.
 */
@Component
@RequiredArgsConstructor
public class ExpiredSubscriptionPurgeScheduler {

    private final SubscriptionService subscriptionService;

    @Scheduled(initialDelayString = "${subscription.purge-interval}",
            fixedDelayString = "${subscription.purge-interval}")
    public void purge() {
        subscriptionService.purgeExpired();
    }
}
