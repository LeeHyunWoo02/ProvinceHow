package SDD.smash.domain.subscription.domain.service;

import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * 구독 신청이 들어왔을 때 확인 메일을 보낼지 정하는 정책.
 *
 * <p>로그인이 없어 누구나 남의 주소로 신청할 수 있으므로, 한 주소가 받는 확인 메일의 양을
 * 세 가지로 묶는다: 같은 신청의 재발송 간격, 한 신청당 발송 횟수, 한 주소의 미확정 신청 수.
 */
public class ConfirmationMailPolicy {

    public enum Decision {
        /** 처음 보는 (이메일, 지역) — 새로 저장하고 보낸다 */
        SEND_NEW,
        /** 만료된 신청 — 같은 행을 새 신청으로 되돌리고 보낸다 */
        RESTART,
        /** 유효한 미확정 신청 — 토큰을 새로 내어 다시 보낸다 */
        RESEND,
        /** 보내지 않는다 */
        SKIP
    }

    private final Duration tokenTtl;
    private final Duration resendInterval;
    private final int maxMailsPerRequest;
    private final int maxPendingPerEmail;

    public ConfirmationMailPolicy(Duration tokenTtl, Duration resendInterval,
                                  int maxMailsPerRequest, int maxPendingPerEmail) {
        if (tokenTtl == null || tokenTtl.isZero() || tokenTtl.isNegative()
                || resendInterval == null || resendInterval.isNegative()
                || maxMailsPerRequest < 1 || maxPendingPerEmail < 1) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "확인 메일 정책 값이 올바르지 않습니다.");
        }
        this.tokenTtl = tokenTtl;
        this.resendInterval = resendInterval;
        this.maxMailsPerRequest = maxMailsPerRequest;
        this.maxPendingPerEmail = maxPendingPerEmail;
    }

    /**
     * @param existing          같은 (이메일, 지역)의 기존 구독
     * @param otherPendingCount 같은 이메일의 <b>다른 지역</b> 미확정(미만료) 신청 수
     */
    public Decision decide(Optional<Subscription> existing, long otherPendingCount, Instant now) {
        boolean roomForPending = otherPendingCount < maxPendingPerEmail;
        if (existing.isEmpty()) {
            return roomForPending ? Decision.SEND_NEW : Decision.SKIP;
        }
        Subscription subscription = existing.get();
        if (subscription.isConfirmed()) {
            return Decision.SKIP;
        }
        if (subscription.isExpired(now)) {
            return roomForPending ? Decision.RESTART : Decision.SKIP;
        }
        return canResend(subscription, now) ? Decision.RESEND : Decision.SKIP;
    }

    public Duration tokenTtl() {
        return tokenTtl;
    }

    private boolean canResend(Subscription subscription, Instant now) {
        if (subscription.confirmMailCount() >= maxMailsPerRequest) {
            return false;
        }
        Instant lastSent = subscription.lastMailSentAt();
        return lastSent == null || !now.isBefore(lastSent.plus(resendInterval));
    }
}
