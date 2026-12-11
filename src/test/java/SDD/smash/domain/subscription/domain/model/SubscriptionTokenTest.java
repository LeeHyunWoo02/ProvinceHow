package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubscriptionTokenTest {

    private final SecureRandom random = new SecureRandom();

    @Test
    @DisplayName("발급한 토큰은 256비트 난수의 base64url 43자이고 매번 다르다")
    void issuesDistinctUrlSafeTokens() {
        SubscriptionToken first = SubscriptionToken.issue(random);
        SubscriptionToken second = SubscriptionToken.issue(random);

        assertThat(first.value()).matches("^[A-Za-z0-9_-]{43}$");
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @DisplayName("해시는 원문과 다르고 같은 원문이면 항상 같다(SHA-256 16진수 64자)")
    void hashesDeterministicallyWithoutExposingRawValue() {
        SubscriptionToken token = SubscriptionToken.issue(random);

        assertThat(token.hash().value()).matches("^[0-9a-f]{64}$").doesNotContain(token.value());
        assertThat(token.hash()).isEqualTo(new SubscriptionToken(token.value()).hash());
        assertThat(token.hash()).isNotEqualTo(SubscriptionToken.issue(random).hash());
    }

    @Test
    @DisplayName("형식이 다른 문자열은 토큰으로 읽히지 않는다")
    void parsesOnlyWellFormedTokens() {
        SubscriptionToken token = SubscriptionToken.issue(random);

        assertThat(SubscriptionToken.parse(token.value())).contains(token);
        assertThat(SubscriptionToken.parse(null)).isEmpty();
        assertThat(SubscriptionToken.parse("")).isEmpty();
        assertThat(SubscriptionToken.parse("short")).isEmpty();
        assertThat(SubscriptionToken.parse(token.value() + "x")).isEmpty();
        assertThat(SubscriptionToken.parse("<script>alert(1)</script>".repeat(2).substring(0, 43))).isEmpty();
    }

    @Test
    @DisplayName("형식이 틀린 값으로 직접 만들면 SUBSCRIPTION_LINK_INVALID 다")
    void rejectsMalformedValue() {
        assertThatThrownBy(() -> new SubscriptionToken("nope"))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_LINK_INVALID);
    }

    @Test
    @DisplayName("toString 에 원문이 드러나지 않는다")
    void hidesRawValueInToString() {
        SubscriptionToken token = SubscriptionToken.issue(random);

        assertThat(token.toString()).doesNotContain(token.value());
    }
}
