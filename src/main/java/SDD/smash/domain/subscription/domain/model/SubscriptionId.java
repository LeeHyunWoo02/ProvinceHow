package SDD.smash.domain.subscription.domain.model;

/** 구독의 식별자. 저장된 뒤에만 존재한다. */
public record SubscriptionId(long value) {

    public static SubscriptionId of(long value) {
        return new SubscriptionId(value);
    }
}
