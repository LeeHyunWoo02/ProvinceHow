package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 구독 확인 메일 한 통에 필요한 내용. 한 신청에서 확인이 필요한 지역들을 한 통에 담는다.
 * 문구와 링크 주소는 발송 어댑터가 만든다.
 *
 * <p>확정 링크는 하나다 — 지역별 확인 토큰을 이은 {@link #confirmTokens()} 로 메일의 지역을 모두 확정한다.
 * 수신 거부(신청 취소) 링크는 지역마다 따로 있다.
 */
public record ConfirmationMail(EmailAddress to, List<Region> regions) {

    public ConfirmationMail {
        if (to == null || regions == null || regions.isEmpty() || regions.stream().anyMatch(Objects::isNull)) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "확인 메일에 담을 지역이 없습니다.");
        }
        regions = List.copyOf(regions);
        if (regions.size() > SubscriptionTokenBundle.MAX_SIZE) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "확인 메일 한 통에 담을 수 있는 지역 수를 넘었습니다.");
        }
    }

    /** 확정 링크에 싣는 토큰 묶음. 메일에 적힌 지역 순서다. */
    public SubscriptionTokenBundle confirmTokens() {
        return SubscriptionTokenBundle.of(regions.stream().map(Region::confirmToken).toList());
    }

    /** 메일에 적는 확정 링크의 유효 기한. 지역마다 다르면 가장 이른 시각이다. */
    public Instant expiresAt() {
        return regions.stream().map(Region::expiresAt).min(Comparator.naturalOrder()).orElseThrow();
    }

    /**
     * 확인을 기다리는 지역 하나.
     *
     * @param confirmToken     이 지역 구독의 확인 토큰(원문). 저장소에는 해시만 있다
     * @param unsubscribeToken 이 지역 신청만 취소하는 수신 거부 토큰
     * @param expiresAt        이 지역 확인 토큰의 유효 기한
     */
    public record Region(String regionName, SubscriptionToken confirmToken,
                         UnsubscribeToken unsubscribeToken, Instant expiresAt) {

        public Region {
            if (regionName == null || confirmToken == null || unsubscribeToken == null || expiresAt == null) {
                throw new DomainException(ErrorCode.VALIDATION_FAILED, "확인 메일의 지역 정보가 비어 있습니다.");
            }
        }
    }
}
