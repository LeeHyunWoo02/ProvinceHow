package SDD.smash.domain.support.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;

import java.util.Optional;

/**
 * 지원정책 번호. 공급처가 정책마다 매기는 고유 번호이며, 같은 정책이 여러 시군구·태그에
 * 실려도 번호는 같다. "처음 수집된 정책인가"를 이 번호로 판단한다.
 *
 * <p>정책명이나 신청 주소는 공급처가 고칠 수 있어 식별자로 쓰지 않는다.
 */
public record SupportPolicyNo(String value) {

    public SupportPolicyNo {
        if (value == null || value.isBlank()) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "지원정책 번호가 비어 있습니다.");
        }
        value = value.strip();
    }

    public static SupportPolicyNo of(String value) {
        return new SupportPolicyNo(value);
    }

    /** 번호가 비어 있으면 empty. 번호를 저장하기 전에 수집된 정책을 복원할 때 쓴다. */
    public static Optional<SupportPolicyNo> ofNullable(String value) {
        return (value == null || value.isBlank()) ? Optional.empty() : Optional.of(new SupportPolicyNo(value));
    }
}
