package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailAddressTest {

    @Test
    @DisplayName("앞뒤 공백을 떼고 소문자로 정규화한다")
    void normalizesByTrimmingAndLowercasing() {
        assertThat(EmailAddress.of("  Hong.Gildong+News@Example.COM \n").value())
                .isEqualTo("hong.gildong+news@example.com");
    }

    @Test
    @DisplayName("표기만 다른 같은 주소는 같은 값이다")
    void treatsDifferentlyCasedAddressesAsEqual() {
        assertThat(EmailAddress.of("USER@example.com")).isEqualTo(EmailAddress.of(" user@example.com"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "plain", "@example.com", "user@", "user@localhost", "user@@example.com",
            "us er@example.com", "user@exam ple.com", "user@-example.com", "user@example..com",
            "user@example.com\r\nBcc: victim@example.com", "한글@example.com"})
    @DisplayName("형식이 틀린 주소는 EMAIL_NOT_VALID 로 거부한다")
    void rejectsMalformedAddress(String raw) {
        assertThatThrownBy(() -> EmailAddress.of(raw))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.EMAIL_NOT_VALID);
    }

    @Test
    @DisplayName("254자를 넘거나 로컬 파트가 64자를 넘으면 거부한다")
    void rejectsTooLongAddress() {
        String longLocal = "a".repeat(65) + "@example.com";
        String longTotal = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(63) + ".com";

        assertThat(longTotal.length()).isGreaterThan(254);
        assertThatThrownBy(() -> EmailAddress.of(longLocal)).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> EmailAddress.of(longTotal)).isInstanceOf(DomainException.class);
    }

    @Test
    @DisplayName("로그용 표기와 toString 은 로컬 파트를 가린다")
    void masksLocalPart() {
        EmailAddress email = EmailAddress.of("gildong@example.com");

        assertThat(email.masked()).isEqualTo("g***@example.com");
        assertThat(email.toString()).isEqualTo("g***@example.com").doesNotContain("gildong");
    }
}
