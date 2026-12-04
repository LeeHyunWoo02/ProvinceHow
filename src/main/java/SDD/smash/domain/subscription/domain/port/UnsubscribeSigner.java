package SDD.smash.domain.subscription.domain.port;

import SDD.smash.domain.subscription.domain.model.Subscription;

/** 수신 거부 토큰의 서명을 만드는 포트. 같은 구독에는 항상 같은 서명이 나온다. */
public interface UnsubscribeSigner {

    /** 저장된(ID 가 있는) 구독의 서명. */
    String sign(Subscription subscription);
}
