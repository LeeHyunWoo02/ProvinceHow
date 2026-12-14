package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubscriptionTokenBundleTest {

    private final SecureRandom random = new SecureRandom();

    private List<SubscriptionToken> issue(int count) {
        return Stream.generate(() -> SubscriptionToken.issue(random)).limit(count).toList();
    }

    @Test
    @DisplayName("링크 문자열은 토큰을 점으로 이은 것이고 다시 읽으면 같은 묶음이다")
    void joinsTokensWithDotAndParsesBack() {
        List<SubscriptionToken> tokens = issue(2);
        SubscriptionTokenBundle bundle = SubscriptionTokenBundle.of(tokens);

        assertThat(bundle.value()).isEqualTo(tokens.get(0).value() + "." + tokens.get(1).value());
        assertThat(SubscriptionTokenBundle.parse(bundle.value())).contains(bundle);
        assertThat(SubscriptionTokenBundle.parse(bundle.value()).orElseThrow().tokens()).containsExactlyElementsOf(tokens);
    }

    @Test
    @DisplayName("토큰 하나짜리 묶음은 예전 단일 토큰 링크와 같은 문자열이라 예전 링크도 읽힌다")
    void singleTokenBundleIsTheLegacyLink() {
        SubscriptionToken token = SubscriptionToken.issue(random);

        assertThat(SubscriptionTokenBundle.of(List.of(token)).value()).isEqualTo(token.value());
        assertThat(SubscriptionTokenBundle.parse(token.value()).orElseThrow().tokens()).containsExactly(token);
    }

    @Test
    @DisplayName("5개까지 읽고, 조각이 5개를 넘으면 모두 형식이 맞아도 링크 전체가 무효다")
    void capsAtFiveParts() {
        String five = SubscriptionTokenBundle.of(issue(5)).value();
        String six = five + "." + SubscriptionToken.issue(random).value();

        assertThat(SubscriptionTokenBundle.parse(five)).hasValueSatisfying(bundle -> assertThat(bundle.tokens()).hasSize(5));
        assertThat(SubscriptionTokenBundle.parse(six)).isEmpty();
    }

    @Test
    @DisplayName("형식이 틀린 조각이 하나라도 있으면 링크 전체가 무효다")
    void rejectsWholeLinkWhenAnyPartIsMalformed() {
        String valid = SubscriptionToken.issue(random).value();

        assertThat(SubscriptionTokenBundle.parse(null)).isEmpty();
        assertThat(SubscriptionTokenBundle.parse("")).isEmpty();
        assertThat(SubscriptionTokenBundle.parse(valid + ".garbage")).isEmpty();
        assertThat(SubscriptionTokenBundle.parse(valid + ".")).isEmpty();
        assertThat(SubscriptionTokenBundle.parse("." + valid)).isEmpty();
        assertThat(SubscriptionTokenBundle.parse(valid + ".." + valid)).isEmpty();
        assertThat(SubscriptionTokenBundle.parse(valid + "," + valid)).isEmpty();
    }

    @Test
    @DisplayName("같은 토큰이 거듭 오면 하나로 친다")
    void collapsesRepeatedTokens() {
        SubscriptionToken token = SubscriptionToken.issue(random);

        assertThat(SubscriptionTokenBundle.parse(token.value() + "." + token.value()).orElseThrow().tokens())
                .containsExactly(token);
    }

    @Test
    @DisplayName("빈 묶음이나 5개를 넘는 묶음은 만들 수 없다(SUBSCRIPTION_LINK_INVALID)")
    void rejectsEmptyOrOversizedBundle() {
        assertThatThrownBy(() -> SubscriptionTokenBundle.of(List.of()))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_LINK_INVALID);
        assertThatThrownBy(() -> SubscriptionTokenBundle.of(issue(6)))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_LINK_INVALID);
    }

    @Test
    @DisplayName("toString 에 토큰 원문이 드러나지 않는다")
    void hidesRawValuesInToString() {
        List<SubscriptionToken> tokens = issue(2);
        SubscriptionTokenBundle bundle = SubscriptionTokenBundle.of(tokens);

        assertThat(bundle.toString()).doesNotContain(tokens.get(0).value()).doesNotContain(tokens.get(1).value());
    }
}
