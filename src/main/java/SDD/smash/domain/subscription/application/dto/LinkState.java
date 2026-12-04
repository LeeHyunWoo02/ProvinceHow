package SDD.smash.domain.subscription.application.dto;

/** 메일 링크(구독 확정·수신 거부)를 열었을 때의 상태. */
public enum LinkState {
    /** 유효한 링크. 아직 실행하지 않았다 */
    READY,
    /** 실행이 끝났다(확정됨 / 해지됨) */
    DONE,
    /** 잘못됐거나 만료됐거나 이미 지워진 링크 */
    INVALID
}
