package SDD.smash.domain.subscription.infrastructure.token;

import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.model.SubscriptionId;
import SDD.smash.domain.subscription.domain.model.SubscriptionStatus;
import SDD.smash.domain.subscription.domain.model.TokenHash;
import SDD.smash.domain.subscription.domain.model.UnsubscribeToken;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HmacUnsubscribeSignerTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";
    private static final Instant NOW = Instant.parse("2026-12-04T03:00:00Z");

    private final HmacUnsubscribeSigner signer = new HmacUnsubscribeSigner(SECRET);

    private static Subscription subscription(long id, String email, String sigungu) {
        return Subscription.reconstitute(SubscriptionId.of(id), EmailAddress.of(email), SigunguCode.of(sigungu),
                SubscriptionStatus.PENDING, NOW, null, TokenHash.of("a".repeat(64)), NOW.plusSeconds(60), NOW, 1, null);
    }

    @Test
    @DisplayName("같은 구독에는 항상 같은 서명이 나오고 토큰 형식에 맞는다")
    void signsDeterministically() {
        Subscription subscription = subscription(7L, "user@example.com", "47170");

        String signature = signer.sign(subscription);

        assertThat(signature).isEqualTo(signer.sign(subscription));
        assertThat(UnsubscribeToken.parse("7." + signature)).isPresent();
    }

    @Test
    @DisplayName("ID·이메일·시군구 중 하나라도 다르면 서명이 달라진다")
    void signatureIsBoundToIdEmailAndRegion() {
        String base = signer.sign(subscription(7L, "user@example.com", "47170"));

        assertThat(signer.sign(subscription(8L, "user@example.com", "47170"))).isNotEqualTo(base);
        assertThat(signer.sign(subscription(7L, "other@example.com", "47170"))).isNotEqualTo(base);
        assertThat(signer.sign(subscription(7L, "user@example.com", "52110"))).isNotEqualTo(base);
    }

    @Test
    @DisplayName("비밀키가 다르면 서명이 달라진다")
    void differentSecretProducesDifferentSignature() {
        Subscription subscription = subscription(7L, "user@example.com", "47170");
        HmacUnsubscribeSigner other = new HmacUnsubscribeSigner("f".repeat(32));

        assertThat(other.sign(subscription)).isNotEqualTo(signer.sign(subscription));
    }

    @Test
    @DisplayName("비밀키가 없거나 32자보다 짧으면 서명하지 않는다")
    void refusesToSignWithoutStrongSecret() {
        Subscription subscription = subscription(7L, "user@example.com", "47170");

        for (String weak : new String[]{null, "", "   ", "short-secret"}) {
            HmacUnsubscribeSigner unconfigured = new HmacUnsubscribeSigner(weak);
            assertThat(unconfigured.isConfigured()).isFalse();
            assertThatThrownBy(() -> unconfigured.sign(subscription))
                    .isInstanceOf(DomainException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE);
        }
        assertThat(signer.isConfigured()).isTrue();
    }
}
