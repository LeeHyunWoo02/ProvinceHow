package SDD.smash.domain.subscription.infrastructure.mail;

import SDD.smash.domain.subscription.domain.model.ConfirmationMail;
import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.SubscriptionId;
import SDD.smash.domain.subscription.domain.model.SubscriptionToken;
import SDD.smash.domain.subscription.domain.model.UnsubscribeToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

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
        assertThat(outgoing.text()).contains(confirmUrl).contains(unsubscribeUrl);
        assertThat(outgoing.unsubscribeUrl()).isEqualTo(unsubscribeUrl);
    }

    @Test
    @DisplayName("기준 주소 끝의 슬래시와 공백은 떼어낸다")
    void trimsTrailingSlashOfBaseUrl() {
        OutgoingMail outgoing = new SubscriptionMailComposer(" https://api.example.com// ").confirmation(mail());

        assertThat(outgoing.unsubscribeUrl()).startsWith("https://api.example.com/api/subscriptions/unsubscribe?");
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
