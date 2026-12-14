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
    private static final String SIGNATURE = "u".repeat(43);

    private static ConfirmationMail mail() {
        return new ConfirmationMail(EmailAddress.of("user@example.com"), "경상북도 안동시",
                new SubscriptionToken(CONFIRM_TOKEN),
                new UnsubscribeToken(SubscriptionId.of(12L), SIGNATURE),
                Instant.parse("2026-12-05T03:00:00Z"));
    }

    @Test
    @DisplayName("확인 메일에는 서비스 이름·지역·메일의 목적·무시 안내·수신 거부 방법이 들어간다")
    void confirmationMailCarriesRequiredContent() {
        OutgoingMail outgoing = new SubscriptionMailComposer("https://api.example.com").confirmation(mail());

        assertThat(outgoing.type()).isEqualTo("confirmation");
        assertThat(outgoing.to()).isEqualTo(EmailAddress.of("user@example.com"));
        assertThat(outgoing.subject()).contains("지방어때").contains("경상북도 안동시");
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
