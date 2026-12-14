package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfirmationMailTest {

    private static final EmailAddress TO = EmailAddress.of("user@example.com");

    private static ConfirmationMail.Region region(String name, char tokenChar, long id, Instant expiresAt) {
        return new ConfirmationMail.Region(name, new SubscriptionToken(String.valueOf(tokenChar).repeat(43)),
                new UnsubscribeToken(SubscriptionId.of(id), "u".repeat(43)), expiresAt);
    }

    @Test
    @DisplayName("확정 토큰 묶음은 메일에 적힌 지역 순서이고, 유효 기한은 가장 이른 시각이다")
    void bundlesTokensInOrderAndUsesEarliestExpiry() {
        Instant early = Instant.parse("2026-12-05T03:00:00Z");
        Instant late = early.plusSeconds(60);
        ConfirmationMail mail = new ConfirmationMail(TO, List.of(
                region("경상북도 안동시", 'a', 1L, late),
                region("전라남도 순천시", 'b', 2L, early)));

        assertThat(mail.confirmTokens().value()).isEqualTo("a".repeat(43) + "." + "b".repeat(43));
        assertThat(mail.expiresAt()).isEqualTo(early);
    }

    @Test
    @DisplayName("지역이 없거나 한도를 넘으면 만들 수 없다")
    void rejectsEmptyOrTooManyRegions() {
        Instant at = Instant.parse("2026-12-05T03:00:00Z");

        assertThatThrownBy(() -> new ConfirmationMail(TO, List.of()))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThatThrownBy(() -> new ConfirmationMail(TO, List.of(
                region("a", 'a', 1L, at), region("b", 'b', 2L, at), region("c", 'c', 3L, at),
                region("d", 'd', 4L, at), region("e", 'e', 5L, at), region("f", 'f', 6L, at))))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
