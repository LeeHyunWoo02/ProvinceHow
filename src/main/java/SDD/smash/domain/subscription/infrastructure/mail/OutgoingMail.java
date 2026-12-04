package SDD.smash.domain.subscription.infrastructure.mail;

import SDD.smash.domain.subscription.domain.model.EmailAddress;

/**
 * 발송 직전의 메일 한 통. 본문은 텍스트다.
 *
 * @param type           메트릭·로그에 쓰는 메일 종류
 * @param unsubscribeUrl 수신 거부 주소. {@code List-Unsubscribe} 헤더에도 실린다
 */
public record OutgoingMail(String type, EmailAddress to, String subject, String text, String unsubscribeUrl) {
}
