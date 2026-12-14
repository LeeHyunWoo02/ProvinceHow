package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;

/**
 * 개인정보 수집·이용 동의. <b>동의하지 않았으면 만들어지지 않는다</b> — 이 값이 있다는 것 자체가
 * 신청자가 동의했다는 뜻이다.
 *
 * <p>구독 신청 유스케이스가 이 타입을 인자로 요구해, 동의 없이 이메일을 받는 경로가 생기지 않게 한다.
 * 동의 사실(시각·문구 버전)은 따로 저장하지 않는다(이슈 #31 결정).
 */
public record PrivacyConsent(boolean agreed) {

    public PrivacyConsent {
        if (!agreed) {
            throw new DomainException(ErrorCode.PRIVACY_CONSENT_REQUIRED,
                    "개인정보 수집·이용에 동의해야 구독을 신청할 수 있습니다.");
        }
    }

    /** 요청 값에서 만든다. 값이 없으면({@code null}) 동의하지 않은 것으로 본다. */
    public static PrivacyConsent of(Boolean agreed) {
        return new PrivacyConsent(Boolean.TRUE.equals(agreed));
    }
}
