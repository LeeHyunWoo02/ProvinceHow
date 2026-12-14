package SDD.smash.domain.subscription.presentation.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 구독 신청 요청. 형식 검증은 값 객체({@code EmailAddress}, {@code SigunguCode})가 한다.
 *
 * @param privacyConsent 개인정보 수집·이용 동의 여부. {@code true} 가 아니면(없거나 {@code false})
 *                       {@code PRIVACY_CONSENT_REQUIRED}(400) 로 거절한다. 프론트는 구독 화면의 동의 체크 값을
 *                       그대로 보낸다. 다른 입력 오류와 구분되도록 Bean Validation 이 아니라 값 객체
 *                       ({@code PrivacyConsent})가 검사한다.
 */
public record SubscribeRequest(
        @NotBlank(message = "이메일은 필수입니다.") String email,
        @NotBlank(message = "지역코드는 필수입니다.") String sigunguCode,
        Boolean privacyConsent) {
}
