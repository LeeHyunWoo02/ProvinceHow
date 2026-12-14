package SDD.smash.global.exception.handler;

import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class ErrorCodeHttpMapperTest {

    @Test
    @DisplayName("구독 신청 요청 제한은 429 로 매핑된다(IpRateLimitFilter 가 직접 쓰는 상태와 같다)")
    void mapsSubscriptionRateLimitToTooManyRequests() {
        assertThat(ErrorCodeHttpMapper.of(ErrorCode.SUBSCRIPTION_RATE_LIMITED)).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    @DisplayName("구독 신청에 개인정보 동의가 없으면 400 으로 매핑된다")
    void mapsMissingPrivacyConsentToBadRequest() {
        assertThat(ErrorCodeHttpMapper.of(ErrorCode.PRIVACY_CONSENT_REQUIRED)).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("구독 신청 지역 수가 한도를 넘으면 400 으로 매핑된다")
    void mapsSubscriptionRegionLimitToBadRequest() {
        assertThat(ErrorCodeHttpMapper.of(ErrorCode.SUBSCRIPTION_REGION_LIMIT_EXCEEDED)).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
