package SDD.smash.domain.subscription.domain.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UnsubscribeTokenTest {

    private static final String SIGNATURE = "A".repeat(43);

    @Test
    @DisplayName("문자열 표기(<ID>.<서명>)와 왕복 변환된다")
    void roundTripsThroughStringForm() {
        UnsubscribeToken token = new UnsubscribeToken(SubscriptionId.of(17L), SIGNATURE);

        assertThat(token.value()).isEqualTo("17." + SIGNATURE);
        assertThat(UnsubscribeToken.parse(token.value())).contains(token);
    }

    @Test
    @DisplayName("형식이 다른 문자열은 읽히지 않는다")
    void rejectsMalformedStrings() {
        assertThat(UnsubscribeToken.parse(null)).isEmpty();
        assertThat(UnsubscribeToken.parse("")).isEmpty();
        assertThat(UnsubscribeToken.parse(SIGNATURE)).isEmpty();
        assertThat(UnsubscribeToken.parse("0." + SIGNATURE)).isEmpty();
        assertThat(UnsubscribeToken.parse("-1." + SIGNATURE)).isEmpty();
        assertThat(UnsubscribeToken.parse("abc." + SIGNATURE)).isEmpty();
        assertThat(UnsubscribeToken.parse("17.short")).isEmpty();
        assertThat(UnsubscribeToken.parse("9999999999999999999999." + SIGNATURE)).isEmpty();
    }

    @Test
    @DisplayName("서명이 같을 때만 일치한다")
    void matchesOnlyTheSameSignature() {
        UnsubscribeToken token = new UnsubscribeToken(SubscriptionId.of(17L), SIGNATURE);

        assertThat(token.matches(SIGNATURE)).isTrue();
        assertThat(token.matches("B".repeat(43))).isFalse();
        assertThat(token.matches(null)).isFalse();
    }
}
