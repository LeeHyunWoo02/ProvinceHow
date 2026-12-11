package SDD.smash.domain.subscription.infrastructure.scheduler;

import SDD.smash.domain.subscription.application.NewPolicyNotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 매일 오전 9시(한국 시간)에 새 청년정책 알림을 보낸다.
 *
 * <p>정책 수집은 기동 시각부터 3일 간격이라 시각이 일정하지 않다. 수집 직후가 아니라 정해진 시각에 보내
 * 새벽에 수집이 끝나도 메일은 아침에 도착하게 한다. 수집과 같은 스케줄러 스레드를 쓰므로 수집이 도는 중이면
 * 끝난 뒤에 실행된다.
 *
 * <p>인바운드 어댑터이므로 유스케이스에 위임만 한다(architecture-conventions §6.3).
 */
@Component
@RequiredArgsConstructor
public class NewPolicyNotificationScheduler {

    private final NewPolicyNotificationService newPolicyNotificationService;

    @Scheduled(cron = "0 0 9 * * *", zone = "Asia/Seoul")
    public void notifyNewPolicies() {
        newPolicyNotificationService.notifyNewPolicies();
    }
}
