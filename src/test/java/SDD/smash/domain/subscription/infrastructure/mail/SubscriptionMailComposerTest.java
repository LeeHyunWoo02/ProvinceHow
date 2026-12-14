package SDD.smash.domain.subscription.infrastructure.mail;

import SDD.smash.domain.subscription.domain.model.ConfirmationMail;
import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.NewPolicyMail;
import SDD.smash.domain.subscription.domain.model.SubscriptionId;
import SDD.smash.domain.subscription.domain.model.SubscriptionToken;
import SDD.smash.domain.subscription.domain.model.UnsubscribeToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SubscriptionMailComposerTest {

    private static final String CONFIRM_TOKEN = "c".repeat(43);
    private static final String SECOND_CONFIRM_TOKEN = "d".repeat(43);
    private static final String SIGNATURE = "u".repeat(43);
    private static final Instant EXPIRES_AT = Instant.parse("2026-12-05T03:00:00Z");

    private static ConfirmationMail.Region confirmRegion(String name, String token, long subscriptionId,
                                                         Instant expiresAt) {
        return new ConfirmationMail.Region(name, new SubscriptionToken(token),
                new UnsubscribeToken(SubscriptionId.of(subscriptionId), SIGNATURE), expiresAt);
    }

    private static ConfirmationMail mail() {
        return new ConfirmationMail(EmailAddress.of("user@example.com"),
                List.of(confirmRegion("경상북도 안동시", CONFIRM_TOKEN, 12L, EXPIRES_AT)));
    }

    private static ConfirmationMail multiRegionMail() {
        return new ConfirmationMail(EmailAddress.of("user@example.com"), List.of(
                confirmRegion("경상북도 안동시", CONFIRM_TOKEN, 12L, EXPIRES_AT.plusSeconds(60)),
                confirmRegion("전라남도 순천시", SECOND_CONFIRM_TOKEN, 13L, EXPIRES_AT)));
    }

    @Test
    @DisplayName("확인 메일에는 서비스 이름·지역·메일의 목적·무시 안내·수신 거부 방법이 들어간다")
    void confirmationMailCarriesRequiredContent() {
        OutgoingMail outgoing = new SubscriptionMailComposer("https://api.example.com").confirmation(mail());

        assertThat(outgoing.type()).isEqualTo("confirmation");
        assertThat(outgoing.to()).isEqualTo(EmailAddress.of("user@example.com"));
        // 지역이 하나면 제목은 지금 문구 그대로다
        assertThat(outgoing.subject()).isEqualTo("[지방어때] 경상북도 안동시 새 청년정책 알림 구독을 확인해 주세요");
        assertThat(outgoing.text())
                .contains("지방어때")
                .contains("경상북도 안동시")
                .contains("새 청년정책")
                .contains("본인이 신청하지 않았다면 이 메일을 무시하셔도 됩니다")
                .contains("수신 거부")
                // 만료 시각은 한국 시간으로 적는다
                .contains("2026-12-05 12:00");
    }

    @Test
    @DisplayName("링크는 공개 API 주소 아래의 확정·수신 거부 경로를 가리킨다")
    void linksPointToPublicApi() {
        OutgoingMail outgoing = new SubscriptionMailComposer("https://api.example.com").confirmation(mail());

        String confirmUrl = "https://api.example.com/api/subscriptions/confirm?token=" + CONFIRM_TOKEN;
        String unsubscribeUrl = "https://api.example.com/api/subscriptions/unsubscribe?token=12." + SIGNATURE;
        assertThat(outgoing.text()).contains(confirmUrl).contains(unsubscribeUrl)
                .contains("개인정보 처리방침: https://api.example.com/api/subscriptions/privacy");
        assertThat(outgoing.unsubscribeUrl()).isEqualTo(unsubscribeUrl);
    }

    @Test
    @DisplayName("기준 주소 끝의 슬래시와 공백은 떼어낸다")
    void trimsTrailingSlashOfBaseUrl() {
        OutgoingMail outgoing = new SubscriptionMailComposer(" https://api.example.com// ").confirmation(mail());

        assertThat(outgoing.unsubscribeUrl()).startsWith("https://api.example.com/api/subscriptions/unsubscribe?");
    }

    @Test
    @DisplayName("여러 지역 확인 메일은 지역을 나열하고, 확정 링크는 토큰을 이은 하나, 신청 취소 링크는 지역마다 단다")
    void multiRegionConfirmationListsRegionsWithOneConfirmLink() {
        OutgoingMail outgoing = new SubscriptionMailComposer("https://api.example.com").confirmation(multiRegionMail());

        String confirmUrl = "https://api.example.com/api/subscriptions/confirm?token="
                + CONFIRM_TOKEN + "." + SECOND_CONFIRM_TOKEN;
        assertThat(outgoing.type()).isEqualTo("confirmation");
        assertThat(outgoing.subject()).isEqualTo("[지방어때] 경상북도 안동시 외 1곳 새 청년정책 알림 구독을 확인해 주세요");
        assertThat(outgoing.text())
                .contains("지방어때")
                .contains("- 경상북도 안동시\n- 전라남도 순천시\n")
                .contains(confirmUrl)
                .contains("본인이 신청하지 않았다면 이 메일을 무시하셔도 됩니다")
                .contains("- 경상북도 안동시: https://api.example.com/api/subscriptions/unsubscribe?token=12." + SIGNATURE)
                .contains("- 전라남도 순천시: https://api.example.com/api/subscriptions/unsubscribe?token=13." + SIGNATURE)
                .contains("개인정보 처리방침: https://api.example.com/api/subscriptions/privacy")
                // 지역마다 기한이 다르면 가장 이른 기한을 적는다(한국 시간)
                .contains("2026-12-05 12:00")
                .doesNotContain("2026-12-05 12:01");
        // 확정 링크는 하나뿐이다
        assertThat(outgoing.text().split("/api/subscriptions/confirm", -1)).hasSize(2);
        // 메일 클라이언트의 수신 거부 버튼은 지역을 고를 수 없으므로 헤더를 달지 않는다
        assertThat(outgoing.unsubscribeUrl()).isNull();
    }

    @Test
    @DisplayName("지역이 셋 이상이면 제목에 첫 지역과 나머지 수를 적는다")
    void subjectCountsRemainingRegions() {
        ConfirmationMail mail = new ConfirmationMail(EmailAddress.of("user@example.com"), List.of(
                confirmRegion("경상북도 안동시", CONFIRM_TOKEN, 12L, EXPIRES_AT),
                confirmRegion("전라남도 순천시", SECOND_CONFIRM_TOKEN, 13L, EXPIRES_AT),
                confirmRegion("전북특별자치도 전주시", "e".repeat(43), 14L, EXPIRES_AT)));

        OutgoingMail outgoing = new SubscriptionMailComposer("https://api.example.com").confirmation(mail);

        assertThat(outgoing.subject()).isEqualTo("[지방어때] 경상북도 안동시 외 2곳 새 청년정책 알림 구독을 확인해 주세요");
    }

    // ------------------------------------------------------------------ 새 정책 알림

    private static NewPolicyMail.Region region(String name, long subscriptionId, NewPolicyMail.Policy... policies) {
        return new NewPolicyMail.Region(name, List.of(policies),
                new UnsubscribeToken(SubscriptionId.of(subscriptionId), SIGNATURE));
    }

    @Test
    @DisplayName("지역이 하나인 알림은 제목에 지역을 적고 수신 거부 헤더를 단다")
    void singleRegionNotificationCarriesRegionAndHeader() {
        NewPolicyMail mail = new NewPolicyMail(EmailAddress.of("user@example.com"), List.of(
                region("경상북도 안동시", 12L,
                        new NewPolicyMail.Policy("청년 월세 지원", "https://example.test/1"),
                        new NewPolicyMail.Policy("청년 전세 대출", " "))));

        OutgoingMail outgoing = new SubscriptionMailComposer("https://api.example.com").newPolicies(mail);

        String unsubscribeUrl = "https://api.example.com/api/subscriptions/unsubscribe?token=12." + SIGNATURE;
        assertThat(outgoing.type()).isEqualTo("new_policy");
        assertThat(outgoing.subject()).isEqualTo("[지방어때] 경상북도 안동시에 새 청년정책 2건이 등록됐습니다");
        assertThat(outgoing.text())
                .contains("■ 경상북도 안동시 (2건)")
                .contains("- 청년 월세 지원\n  신청: https://example.test/1")
                // 신청 주소가 비면 신청 줄을 적지 않는다
                .contains("- 청년 전세 대출\n")
                .doesNotContain("신청:  ")
                .contains("수신 거부")
                .contains(unsubscribeUrl)
                .contains("개인정보 처리방침: https://api.example.com/api/subscriptions/privacy");
        assertThat(outgoing.unsubscribeUrl()).isEqualTo(unsubscribeUrl);
    }

    @Test
    @DisplayName("지역이 여럿인 알림은 지역마다 수신 거부 링크를 적고 헤더는 달지 않는다")
    void multiRegionNotificationListsPerRegionLinksWithoutHeader() {
        NewPolicyMail mail = new NewPolicyMail(EmailAddress.of("user@example.com"), List.of(
                region("경상북도 안동시", 12L, new NewPolicyMail.Policy("청년 월세 지원", "https://example.test/1")),
                region("전북특별자치도 전주시", 13L, new NewPolicyMail.Policy(null, ""))));

        OutgoingMail outgoing = new SubscriptionMailComposer("https://api.example.com").newPolicies(mail);

        assertThat(outgoing.subject()).isEqualTo("[지방어때] 관심 지역에 새 청년정책 2건이 등록됐습니다");
        assertThat(outgoing.text())
                .contains("■ 경상북도 안동시 (1건)")
                .contains("■ 전북특별자치도 전주시 (1건)")
                .contains("- (이름 없음)")
                .contains("- 경상북도 안동시: https://api.example.com/api/subscriptions/unsubscribe?token=12." + SIGNATURE)
                .contains("- 전북특별자치도 전주시: https://api.example.com/api/subscriptions/unsubscribe?token=13." + SIGNATURE);
        assertThat(outgoing.unsubscribeUrl()).isNull();
    }

    @Test
    @DisplayName("기준 주소가 비어 있으면 없는 것으로 본다")
    void detectsMissingBaseUrl() {
        assertThat(new SubscriptionMailComposer("").hasBaseUrl()).isFalse();
        assertThat(new SubscriptionMailComposer(null).hasBaseUrl()).isFalse();
        assertThat(new SubscriptionMailComposer("  ").hasBaseUrl()).isFalse();
        assertThat(new SubscriptionMailComposer("https://api.example.com").hasBaseUrl()).isTrue();
    }
}
