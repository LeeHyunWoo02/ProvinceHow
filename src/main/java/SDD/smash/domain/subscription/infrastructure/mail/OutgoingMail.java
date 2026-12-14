package SDD.smash.domain.subscription.infrastructure.mail;

import SDD.smash.domain.subscription.domain.model.EmailAddress;

/**
 * 발송 직전의 메일 한 통. 본문은 텍스트다.
 *
 * @param type           메트릭·로그에 쓰는 메일 종류
 * @param unsubscribeUrl {@code List-Unsubscribe} 헤더에 실을 수신 거부 주소. {@code null} 이면 헤더를 붙이지 않는다
 *                       (지역이 여럿인 알림·확인 메일 — 해지할 지역을 본문 링크로 고르게 한다)
 */
public record OutgoingMail(String type, EmailAddress to, String subject, String text, String unsubscribeUrl) {
}
