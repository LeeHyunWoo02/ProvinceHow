package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubscriptionRegionsTest {

    private static final SigunguCode ANDONG = SigunguCode.of("47170");
    private static final SigunguCode SUNCHEON = SigunguCode.of("46150");

    @Test
    @DisplayName("중복은 하나로 치고 신청한 순서를 지킨다")
    void collapsesDuplicatesKeepingOrder() {
        SubscriptionRegions regions = SubscriptionRegions.of(SUNCHEON, ANDONG, SUNCHEON, ANDONG);

        assertThat(regions.codes()).containsExactly(SUNCHEON, ANDONG);
        assertThat(regions.size()).isEqualTo(2);
        assertThat(regions).isEqualTo(SubscriptionRegions.of(SUNCHEON, ANDONG));
    }

    @Test
    @DisplayName("5곳까지 받고, 중복을 뺀 지역이 5곳을 넘으면 SUBSCRIPTION_REGION_LIMIT_EXCEEDED 다")
    void acceptsUpToFiveDistinctRegions() {
        assertThat(SubscriptionRegions.fromRaw(List.of("11110", "26110", "27110", "28110", "29110")).size())
                .isEqualTo(5);
        // 중복이 섞여 6개여도 서로 다른 지역이 5곳이면 받는다
        assertThat(SubscriptionRegions.fromRaw(List.of("11110", "26110", "27110", "28110", "29110", "11110")).size())
                .isEqualTo(5);

        assertThatThrownBy(() -> SubscriptionRegions.fromRaw(List.of("11110", "26110", "27110", "28110", "29110", "30110")))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_REGION_LIMIT_EXCEEDED);
        assertThatThrownBy(() -> new SubscriptionRegions(List.of(
                SigunguCode.of("11110"), SigunguCode.of("26110"), SigunguCode.of("27110"),
                SigunguCode.of("28110"), SigunguCode.of("29110"), SigunguCode.of("30110"))))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_REGION_LIMIT_EXCEEDED);
    }

    @Test
    @DisplayName("요청 값에서 만들 때는 지역 수를 코드 형식보다 먼저 본다")
    void checksCountBeforeCodeFormat() {
        assertThatThrownBy(() -> SubscriptionRegions.fromRaw(List.of("abc", "26110", "27110", "28110", "29110", "30110")))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_REGION_LIMIT_EXCEEDED);

        assertThatThrownBy(() -> SubscriptionRegions.fromRaw(List.of("47170", "abc")))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ADDRESS_CODE_NOT_FOUND);
    }

    @Test
    @DisplayName("지역이 하나도 없으면 VALIDATION_FAILED 다")
    void rejectsEmpty() {
        assertThatThrownBy(() -> SubscriptionRegions.fromRaw(List.of()))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThatThrownBy(() -> SubscriptionRegions.fromRaw(null))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThatThrownBy(() -> SubscriptionRegions.of(ANDONG, null))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
