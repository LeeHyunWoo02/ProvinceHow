package SDD.smash.domain.support.application.dto;

import SDD.smash.domain.support.domain.model.SupportPolicy;

/**
 * 어느 기간에 처음 수집된 지원정책 한 건. 구독 알림이 support 에 새 정책을 묻는 통로의 출력이다.
 *
 * @param policyNo 정책 번호. 여러 지역 결과를 합칠 때 같은 정책인지 가리는 데 쓴다
 * @param applyUrl 신청 주소. 공급처가 비워 두면 {@code null} 이거나 빈 문자열이다
 */
public record NewSupportPolicyView(String policyNo, String name, String applyUrl) {

    public static NewSupportPolicyView from(SupportPolicy policy) {
        return new NewSupportPolicyView(policy.policyNo().value(), policy.name(), policy.applyUrl());
    }
}
