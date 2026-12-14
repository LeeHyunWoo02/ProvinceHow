package SDD.smash.domain.subscription.application.dto;

import java.util.List;

/**
 * 메일 링크 처리 결과. 지역 이름은 링크가 유효할 때만 채워진다.
 *
 * <p>확정 링크는 여러 지역을 한 번에 다루므로 지역 이름이 여럿일 수 있다(링크에 실린 순서).
 * 수신 거부 링크는 언제나 한 지역이다.
 */
public record SubscriptionLinkView(LinkState state, List<String> regionNames) {

    public SubscriptionLinkView {
        regionNames = (regionNames == null) ? List.of() : List.copyOf(regionNames);
    }

    public static SubscriptionLinkView invalid() {
        return new SubscriptionLinkView(LinkState.INVALID, List.of());
    }
}
