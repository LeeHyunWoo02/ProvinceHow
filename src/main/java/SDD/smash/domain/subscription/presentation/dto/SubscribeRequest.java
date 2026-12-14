package SDD.smash.domain.subscription.presentation.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;

import java.util.List;

/**
 * 구독 신청 요청. 형식 검증은 값 객체({@code EmailAddress}, {@code SubscriptionRegions}, {@code SigunguCode})가 한다.
 *
 * @param sigunguCodes   구독할 시군구 코드들. 중복은 하나로 치며 서로 다른 지역은 5곳까지다
 *                       (넘으면 {@code SUBSCRIPTION_REGION_LIMIT_EXCEEDED}(400)).
 * @param sigunguCode    <b>하위 호환용</b> 단일 시군구 코드. 프론트가 {@code sigunguCodes} 로 옮겨 가는 동안만 받는다.
 *                       {@code sigunguCode} 와 {@code sigunguCodes} 중 정확히 하나만 보내야 한다 — 둘 다 오거나
 *                       둘 다 없으면(빈 값·빈 배열 포함) {@code VALIDATION_FAILED}(400) 다.
 * @param privacyConsent 개인정보 수집·이용 동의 여부. {@code true} 가 아니면(없거나 {@code false})
 *                       {@code PRIVACY_CONSENT_REQUIRED}(400) 로 거절한다. 프론트는 구독 화면의 동의 체크 값을
 *                       그대로 보낸다. 다른 입력 오류와 구분되도록 Bean Validation 이 아니라 값 객체
 *                       ({@code PrivacyConsent})가 검사한다.
 */
public record SubscribeRequest(
        @NotBlank(message = "이메일은 필수입니다.") String email,
        String sigunguCode,
        List<@NotBlank(message = "지역코드는 비어 있을 수 없습니다.") String> sigunguCodes,
        Boolean privacyConsent) {

    /** 지역은 {@code sigunguCode} 와 {@code sigunguCodes} 중 정확히 하나로 받는다. */
    @JsonIgnore
    @AssertTrue(message = "지역코드는 sigunguCode 와 sigunguCodes 중 하나로만 보내야 합니다.")
    public boolean isSingleRegionField() {
        return hasLegacyCode() != hasCodeList();
    }

    /** 보낸 쪽 필드의 시군구 코드들. {@link #isSingleRegionField()} 검증을 통과한 뒤에만 부른다. */
    public List<String> regionCodes() {
        return hasCodeList() ? sigunguCodes : List.of(sigunguCode);
    }

    private boolean hasLegacyCode() {
        return sigunguCode != null && !sigunguCode.isBlank();
    }

    private boolean hasCodeList() {
        return sigunguCodes != null && !sigunguCodes.isEmpty();
    }
}
