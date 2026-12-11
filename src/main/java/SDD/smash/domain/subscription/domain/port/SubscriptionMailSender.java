package SDD.smash.domain.subscription.domain.port;

import SDD.smash.domain.subscription.domain.model.ConfirmationMail;

/**
 * 구독자에게 메일을 보내는 포트.
 *
 * <p>실패하면 재시도하지 않고 {@code DomainException} 을 던진다:
 * 발송 수단이 설정되지 않았으면 {@code SUBSCRIPTION_MAIL_UNAVAILABLE},
 * 발송에 실패했으면 {@code SUBSCRIPTION_MAIL_SEND_FAILED}.
 */
public interface SubscriptionMailSender {

    /** 지금 메일을 보낼 수 있는 상태가 아니면 {@code SUBSCRIPTION_MAIL_UNAVAILABLE} 을 던진다. */
    void ensureAvailable();

    void sendConfirmation(ConfirmationMail mail);
}
