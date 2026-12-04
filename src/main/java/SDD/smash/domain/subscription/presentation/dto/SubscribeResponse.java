package SDD.smash.domain.subscription.presentation.dto;

/**
 * 구독 신청 응답. 처음 보는 주소든 이미 구독 중인 주소든 항상 같은 값이다 -
 * 응답으로 구독 여부를 알아낼 수 없게 하기 위해서다.
 */
public record SubscribeResponse(boolean accepted) {

    public static SubscribeResponse ok() {
        return new SubscribeResponse(true);
    }
}
