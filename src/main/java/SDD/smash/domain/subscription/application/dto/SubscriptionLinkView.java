package SDD.smash.domain.subscription.application.dto;

/** 메일 링크 처리 결과. 지역 이름은 링크가 유효할 때만 채워진다. */
public record SubscriptionLinkView(LinkState state, String regionName) {

    public static SubscriptionLinkView invalid() {
        return new SubscriptionLinkView(LinkState.INVALID, null);
    }
}
