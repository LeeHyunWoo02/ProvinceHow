package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;

import java.util.List;

/**
 * 새 청년정책 알림 메일 한 통에 필요한 내용. 한 이메일이 구독한 여러 지역을 한 통에 담는다.
 * 문구와 링크 주소는 발송 어댑터가 만든다.
 *
 * <p>새 정책이 없는 지역은 담지 않는다. 그래서 지역도, 지역마다의 정책도 하나 이상이다.
 */
public record NewPolicyMail(EmailAddress to, List<Region> regions) {

    public NewPolicyMail {
        if (to == null || regions == null || regions.isEmpty()) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "알림 메일에 담을 지역이 없습니다.");
        }
        regions = List.copyOf(regions);
    }

    /** 메일에 담긴 정책 수. 여러 지역에 같이 실린 정책은 지역마다 센다. */
    public int policyCount() {
        return regions.stream().mapToInt(region -> region.policies().size()).sum();
    }

    /**
     * 한 지역의 새 정책.
     *
     * @param unsubscribeToken 이 지역 구독만 해지하는 수신 거부 토큰
     */
    public record Region(String regionName, List<Policy> policies, UnsubscribeToken unsubscribeToken) {

        public Region {
            if (regionName == null || unsubscribeToken == null || policies == null || policies.isEmpty()) {
                throw new DomainException(ErrorCode.VALIDATION_FAILED, "알림 메일의 지역 정보가 비어 있습니다.");
            }
            policies = List.copyOf(policies);
        }
    }

    /**
     * 알릴 정책 한 건.
     *
     * @param applyUrl 신청 주소. 공급처가 비워 두면 {@code null} 이거나 빈 문자열이다
     */
    public record Policy(String name, String applyUrl) {
    }
}
