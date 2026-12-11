package SDD.smash.domain.subscription.infrastructure.mail;

import SDD.smash.domain.subscription.domain.model.ConfirmationMail;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 구독 메일의 제목·본문·링크를 만든다. 순수 함수다.
 *
 * <p>링크는 프론트엔드가 아니라 이 백엔드의 공개 주소를 가리킨다. 모든 메일에 수신 거부 방법을 넣는다.
 */
class SubscriptionMailComposer {

    static final String TYPE_CONFIRMATION = "confirmation";
    static final String CONFIRM_PATH = "/api/subscriptions/confirm";
    static final String UNSUBSCRIBE_PATH = "/api/subscriptions/unsubscribe";

    private static final DateTimeFormatter EXPIRES_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Seoul"));

    private final String baseUrl;

    /** @param publicBaseUrl 공개 API 주소(예: {@code https://api.jibang.site}). 끝의 {@code /} 는 떼어낸다 */
    SubscriptionMailComposer(String publicBaseUrl) {
        String trimmed = (publicBaseUrl == null) ? "" : publicBaseUrl.strip();
        this.baseUrl = trimmed.replaceAll("/+$", "");
    }

    boolean hasBaseUrl() {
        return !baseUrl.isEmpty();
    }

    OutgoingMail confirmation(ConfirmationMail mail) {
        String confirmUrl = baseUrl + CONFIRM_PATH + "?token=" + mail.confirmToken().value();
        String unsubscribeUrl = unsubscribeUrl(mail.unsubscribeToken().value());

        String subject = "[지방어때] " + mail.regionName() + " 새 청년정책 알림 구독을 확인해 주세요";
        String text = """
                안녕하세요, 지방어때입니다.

                %s에 새 청년정책이 등록되면 이메일로 알려 드리는 알림 구독 신청을 받았습니다.
                아래 링크를 열고 [구독 확정하기] 버튼을 누르면 구독이 완료됩니다.

                %s

                이 링크는 %s(한국 시간)까지 유효합니다.

                본인이 신청하지 않았다면 이 메일을 무시하셔도 됩니다.
                확정하지 않으면 알림 메일은 발송되지 않으며, 신청 정보는 유효 기간이 지나면 삭제됩니다.

                ――――――――――
                수신 거부: 아래 링크를 열고 [수신 거부하기] 버튼을 누르면 바로 해지되고, 이메일 주소도 삭제됩니다.
                %s
                """.formatted(mail.regionName(), confirmUrl, EXPIRES_FORMAT.format(mail.expiresAt()), unsubscribeUrl);

        return new OutgoingMail(TYPE_CONFIRMATION, mail.to(), subject, text, unsubscribeUrl);
    }

    private String unsubscribeUrl(String token) {
        return baseUrl + UNSUBSCRIBE_PATH + "?token=" + token;
    }
}
