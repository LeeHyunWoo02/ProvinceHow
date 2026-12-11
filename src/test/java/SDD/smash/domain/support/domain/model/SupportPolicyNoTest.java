package SDD.smash.domain.support.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SupportPolicyNoTest {

    @Test
    @DisplayName("앞뒤 공백을 떼고 같은 번호는 같은 값이다")
    void stripsAndComparesByValue() {
        assertThat(SupportPolicyNo.of(" R2025010100001 ")).isEqualTo(SupportPolicyNo.of("R2025010100001"));
        assertThat(SupportPolicyNo.of(" R2025010100001 ").value()).isEqualTo("R2025010100001");
    }

    @Test
    @DisplayName("빈 번호로는 만들 수 없다")
    void rejectsBlank() {
        assertThatThrownBy(() -> SupportPolicyNo.of(" "))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThatThrownBy(() -> SupportPolicyNo.of(null))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("비어 있을 수 있는 값은 empty 로 받는다")
    void ofNullableReturnsEmptyForBlank() {
        assertThat(SupportPolicyNo.ofNullable(null)).isEmpty();
        assertThat(SupportPolicyNo.ofNullable("")).isEmpty();
        assertThat(SupportPolicyNo.ofNullable("R2025010100001")).contains(SupportPolicyNo.of("R2025010100001"));
    }
}
