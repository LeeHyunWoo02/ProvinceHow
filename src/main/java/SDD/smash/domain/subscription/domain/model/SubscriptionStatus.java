package SDD.smash.domain.subscription.domain.model;

/** 구독 상태. 확인 메일의 링크로 확정하기 전에는 알림 대상이 아니다. */
public enum SubscriptionStatus {
    PENDING,
    CONFIRMED
}
