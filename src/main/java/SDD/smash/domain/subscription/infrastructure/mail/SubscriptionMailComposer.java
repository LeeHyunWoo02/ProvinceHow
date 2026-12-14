package SDD.smash.domain.subscription.infrastructure.mail;

import SDD.smash.domain.subscription.domain.model.ConfirmationMail;
import SDD.smash.domain.subscription.domain.model.NewPolicyMail;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 구독 메일의 제목·본문·링크를 만든다. 순수 함수다.
 *
 * <p>링크는 프론트엔드가 아니라 이 백엔드의 공개 주소를 가리킨다. 모든 메일에 수신 거부 방법을 넣는다.
 */
class SubscriptionMailComposer {

    static final String TYPE_CONFIRMATION = "confirmation";
    static final String TYPE_NEW_POLICY = "new_policy";
    static final String CONFIRM_PATH = "/api/subscriptions/confirm";
    static final String UNSUBSCRIBE_PATH = "/api/subscriptions/unsubscribe";
    static final String PRIVACY_PATH = "/api/subscriptions/privacy";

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

    /**
     * 구독 확인 메일. 확정 링크는 하나(지역별 토큰을 이은 묶음)이고, 수신 거부 링크는 지역마다 단다.
     *
     * <p>{@code List-Unsubscribe} 헤더는 알림 메일과 같은 이유로 <b>지역이 하나일 때만</b> 붙인다.
     */
    OutgoingMail confirmation(ConfirmationMail mail) {
        List<ConfirmationMail.Region> regions = mail.regions();
        String confirmUrl = baseUrl + CONFIRM_PATH + "?token=" + mail.confirmTokens().value();
        String expires = EXPIRES_FORMAT.format(mail.expiresAt());
        return regions.size() == 1
                ? singleRegionConfirmation(mail, regions.get(0), confirmUrl, expires)
                : multiRegionConfirmation(mail, regions, confirmUrl, expires);
    }

    private OutgoingMail singleRegionConfirmation(ConfirmationMail mail, ConfirmationMail.Region region,
                                                  String confirmUrl, String expires) {
        String unsubscribeUrl = unsubscribeUrl(region.unsubscribeToken().value());

        String subject = "[지방어때] " + region.regionName() + " 새 청년정책 알림 구독을 확인해 주세요";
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

                개인정보 처리방침: %s
                """.formatted(region.regionName(), confirmUrl, expires, unsubscribeUrl, privacyUrl());

        return new OutgoingMail(TYPE_CONFIRMATION, mail.to(), subject, text, unsubscribeUrl);
    }

    private OutgoingMail multiRegionConfirmation(ConfirmationMail mail, List<ConfirmationMail.Region> regions,
                                                 String confirmUrl, String expires) {
        String subject = "[지방어때] " + regions.get(0).regionName() + " 외 " + (regions.size() - 1)
                + "곳 새 청년정책 알림 구독을 확인해 주세요";

        StringBuilder regionList = new StringBuilder();
        StringBuilder unsubscribeList = new StringBuilder();
        for (ConfirmationMail.Region region : regions) {
            regionList.append("- ").append(region.regionName()).append('\n');
            unsubscribeList.append("- ").append(region.regionName()).append(": ")
                    .append(unsubscribeUrl(region.unsubscribeToken().value())).append('\n');
        }

        String text = """
                안녕하세요, 지방어때입니다.

                아래 %d개 지역에 새 청년정책이 등록되면 이메일로 알려 드리는 알림 구독 신청을 받았습니다.
                %s
                아래 링크를 열고 [구독 확정하기] 버튼을 한 번 누르면 위 지역의 구독이 모두 완료됩니다.

                %s

                이 링크는 %s(한국 시간)까지 유효합니다.

                본인이 신청하지 않았다면 이 메일을 무시하셔도 됩니다.
                확정하지 않으면 알림 메일은 발송되지 않으며, 신청 정보는 유효 기간이 지나면 삭제됩니다.

                ――――――――――
                수신 거부: 지역별로 신청을 취소할 수 있습니다. 링크를 열고 [수신 거부하기] 버튼을 누르면 그 지역이 바로 해지되고, 그 지역 구독 정보도 삭제됩니다.
                %s
                개인정보 처리방침: %s
                """.formatted(regions.size(), regionList, confirmUrl, expires, unsubscribeList, privacyUrl());

        return new OutgoingMail(TYPE_CONFIRMATION, mail.to(), subject, text, null);
    }

    /**
     * 새 청년정책 알림. 지역마다 정책 이름과 신청 주소를 적고, 끝에 지역별 수신 거부 링크를 단다.
     *
     * <p>{@code List-Unsubscribe} 헤더는 <b>지역이 하나일 때만</b> 붙인다. 메일 클라이언트의 수신 거부 버튼은
     * 주소 하나만 부르므로, 지역이 여럿이면 어느 지역을 해지할지 사용자가 고를 수 없다. 그때는 본문의
     * 지역별 링크로만 해지한다.
     */
    OutgoingMail newPolicies(NewPolicyMail mail) {
        List<NewPolicyMail.Region> regions = mail.regions();
        boolean singleRegion = regions.size() == 1;

        String target = singleRegion ? regions.get(0).regionName() : "관심 지역";
        String subject = "[지방어때] " + target + "에 새 청년정책 " + mail.policyCount() + "건이 등록됐습니다";

        StringBuilder text = new StringBuilder("""
                안녕하세요, 지방어때입니다.

                구독하신 지역에 새 청년정책이 등록되었습니다.
                """);
        for (NewPolicyMail.Region region : regions) {
            text.append("\n■ ").append(region.regionName())
                    .append(" (").append(region.policies().size()).append("건)\n");
            for (NewPolicyMail.Policy policy : region.policies()) {
                text.append("- ").append(isBlank(policy.name()) ? "(이름 없음)" : policy.name().strip()).append('\n');
                if (!isBlank(policy.applyUrl())) {
                    text.append("  신청: ").append(policy.applyUrl().strip()).append('\n');
                }
            }
        }

        text.append("\n――――――――――\n");
        if (singleRegion) {
            text.append("수신 거부: 아래 링크를 열고 [수신 거부하기] 버튼을 누르면 이 지역 알림이 바로 해지되고,"
                    + " 구독 정보도 삭제됩니다.\n");
            text.append(unsubscribeUrl(regions.get(0).unsubscribeToken().value())).append('\n');
        } else {
            text.append("수신 거부: 지역별로 해지할 수 있습니다. 링크를 열고 [수신 거부하기] 버튼을 누르면"
                    + " 그 지역 알림이 바로 해지되고, 그 지역 구독 정보도 삭제됩니다.\n");
            for (NewPolicyMail.Region region : regions) {
                text.append("- ").append(region.regionName()).append(": ")
                        .append(unsubscribeUrl(region.unsubscribeToken().value())).append('\n');
            }
        }
        text.append("\n개인정보 처리방침: ").append(privacyUrl()).append('\n');

        String headerUrl = singleRegion ? unsubscribeUrl(regions.get(0).unsubscribeToken().value()) : null;
        return new OutgoingMail(TYPE_NEW_POLICY, mail.to(), subject, text.toString(), headerUrl);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String unsubscribeUrl(String token) {
        return baseUrl + UNSUBSCRIBE_PATH + "?token=" + token;
    }

    private String privacyUrl() {
        return baseUrl + PRIVACY_PATH;
    }
}
