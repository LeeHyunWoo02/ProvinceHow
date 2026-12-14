package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * 구독 신청 한 건에 담긴 지역들. 중복을 뺀 1~{@value #MAX_SIZE}곳이며, 신청한 순서를 지킨다.
 *
 * <p>이 상한이 곧 확인 메일 한 통에 담기는 지역 수, 확정 링크 하나에 실리는 토큰 수의 상한이다
 * ({@link SubscriptionTokenBundle}). 구독 행은 여전히 (이메일, 지역)마다 하나다.
 */
public record SubscriptionRegions(List<SigunguCode> codes) {

    public static final int MAX_SIZE = 5;

    public SubscriptionRegions {
        if (codes == null || codes.isEmpty() || codes.stream().anyMatch(Objects::isNull)) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "구독할 지역이 없습니다.");
        }
        codes = List.copyOf(new LinkedHashSet<>(codes));
        requireWithinLimit(codes.size());
    }

    public static SubscriptionRegions of(SigunguCode... codes) {
        return new SubscriptionRegions(codes == null ? null : Arrays.asList(codes));
    }

    /**
     * 요청으로 받은 시군구 코드 문자열에서 만든다.
     *
     * <p>지역 수를 코드 형식보다 먼저 본다 — 중복을 뺀 값이 {@value #MAX_SIZE}개를 넘으면 형식과 상관없이
     * {@code SUBSCRIPTION_REGION_LIMIT_EXCEEDED} 다. 그다음 형식이 틀린 코드는 {@code ADDRESS_CODE_NOT_FOUND} 다.
     */
    public static SubscriptionRegions fromRaw(List<String> rawCodes) {
        if (rawCodes == null || rawCodes.isEmpty()) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "구독할 지역이 없습니다.");
        }
        List<String> distinct = rawCodes.stream().distinct().toList();
        requireWithinLimit(distinct.size());
        return new SubscriptionRegions(distinct.stream().map(SigunguCode::of).toList());
    }

    public int size() {
        return codes.size();
    }

    private static void requireWithinLimit(int size) {
        if (size > MAX_SIZE) {
            throw new DomainException(ErrorCode.SUBSCRIPTION_REGION_LIMIT_EXCEEDED,
                    "한 번에 구독할 수 있는 지역은 " + MAX_SIZE + "곳까지입니다.");
        }
    }
}
