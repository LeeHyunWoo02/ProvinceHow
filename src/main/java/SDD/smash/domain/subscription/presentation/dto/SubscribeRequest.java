package SDD.smash.domain.subscription.presentation.dto;

import jakarta.validation.constraints.NotBlank;

/** 구독 신청 요청. 형식 검증은 값 객체({@code EmailAddress}, {@code SigunguCode})가 한다. */
public record SubscribeRequest(
        @NotBlank(message = "이메일은 필수입니다.") String email,
        @NotBlank(message = "지역코드는 필수입니다.") String sigunguCode) {
}
