package SDD.smash.domain.subscription.domain.model;

import java.time.Instant;

/** 구독 확인 메일 한 통에 필요한 내용. 문구와 링크 주소는 발송 어댑터가 만든다. */
public record ConfirmationMail(EmailAddress to,
                               String regionName,
                               SubscriptionToken confirmToken,
                               UnsubscribeToken unsubscribeToken,
                               Instant expiresAt) {
}
