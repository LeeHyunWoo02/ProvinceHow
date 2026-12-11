package SDD.smash.domain.subscription.infrastructure.mail;

import SDD.smash.domain.subscription.domain.model.ConfirmationMail;
import SDD.smash.domain.subscription.domain.model.NewPolicyMail;
import SDD.smash.domain.subscription.domain.port.SubscriptionMailSender;
import SDD.smash.domain.subscription.infrastructure.token.HmacUnsubscribeSigner;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import SDD.smash.global.metrics.MailMetrics;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 구독 메일 발송 포트 구현. 문구·링크를 만들어 {@link SmtpMailClient} 로 보낸다.
 *
 * <p>발송에 필요한 설정(SMTP, 링크 기준 주소, 토큰 비밀키) 중 하나라도 없으면 "보낼 수 없음"이다.
 * 이때 신청을 조용히 받아 두면 사용자가 오지 않는 메일을 기다리게 되므로 오류로 알린다.
 */
@Component
@Slf4j
public class SubscriptionMailSenderAdapter implements SubscriptionMailSender {

    private final SmtpMailClient smtpMailClient;
    private final HmacUnsubscribeSigner unsubscribeSigner;
    private final SubscriptionMailComposer composer;
    private final MailMetrics mailMetrics;

    public SubscriptionMailSenderAdapter(SmtpMailClient smtpMailClient,
                                         HmacUnsubscribeSigner unsubscribeSigner,
                                         @Value("${subscription.public-base-url}") String publicBaseUrl,
                                         MailMetrics mailMetrics) {
        this.smtpMailClient = smtpMailClient;
        this.unsubscribeSigner = unsubscribeSigner;
        this.composer = new SubscriptionMailComposer(publicBaseUrl);
        this.mailMetrics = mailMetrics;
    }

    @PostConstruct
    void logAvailability() {
        List<String> missing = missingSettings();
        if (missing.isEmpty()) {
            log.info("[subscription] 구독 메일 발송 사용 가능");
        } else {
            log.warn("[subscription] 구독 메일 발송 비활성 - 구독 신청은 SUBSCRIPTION_MAIL_UNAVAILABLE 로 응답한다. 없는 설정={}",
                    missing);
        }
    }

    @Override
    public void ensureAvailable() {
        if (!isAvailable()) {
            mailMetrics.skipped(SubscriptionMailComposer.TYPE_CONFIRMATION);
            throw new DomainException(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE, "지금은 구독 신청을 받을 수 없습니다.");
        }
    }

    @Override
    public boolean isAvailable() {
        return missingSettings().isEmpty();
    }

    @Override
    public void sendConfirmation(ConfirmationMail mail) {
        ensureAvailable();
        smtpMailClient.send(composer.confirmation(mail));
    }

    @Override
    public void sendNewPolicies(NewPolicyMail mail) {
        if (!isAvailable()) {
            mailMetrics.skipped(SubscriptionMailComposer.TYPE_NEW_POLICY);
            throw new DomainException(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE, "지금은 메일을 보낼 수 없습니다.");
        }
        smtpMailClient.send(composer.newPolicies(mail));
    }

    /** 값이 아니라 설정 이름만 돌려준다(로그용). */
    private List<String> missingSettings() {
        List<String> missing = new ArrayList<>();
        if (!smtpMailClient.isConfigured()) {
            missing.add("MAIL_HOST/MAIL_FROM");
        }
        if (!composer.hasBaseUrl()) {
            missing.add("API_PUBLIC_URL");
        }
        if (!unsubscribeSigner.isConfigured()) {
            missing.add("SUBSCRIPTION_TOKEN_SECRET(32자 이상)");
        }
        return missing;
    }
}
