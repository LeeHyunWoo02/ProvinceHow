package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PrivacyConsentTest {

    @Test
    @DisplayName("동의했으면 만들어진다")
    void createsWhenAgreed() {
        assertThat(PrivacyConsent.of(true).agreed()).isTrue();
    }

    @Test
    @DisplayName("동의하지 않았으면 PRIVACY_CONSENT_REQUIRED 로 거절한다")
    void rejectsWhenNotAgreed() {
        assertThatThrownBy(() -> PrivacyConsent.of(false))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PRIVACY_CONSENT_REQUIRED);
    }

    @Test
    @DisplayName("값이 없으면 동의하지 않은 것으로 본다")
    void treatsMissingValueAsNotAgreed() {
        assertThatThrownBy(() -> PrivacyConsent.of(null))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PRIVACY_CONSENT_REQUIRED);
    }
}
