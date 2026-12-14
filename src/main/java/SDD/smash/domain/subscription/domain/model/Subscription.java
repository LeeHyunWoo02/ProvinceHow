package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;

import java.time.Duration;
import java.time.Instant;

/**
 * 한 이메일의 한 지역에 대한 새 청년정책 알림 구독 (Aggregate Root).
 *
 * <p>신청하면 {@code PENDING} 이고, 확인 메일의 링크로 확정해야 {@code CONFIRMED} 가 된다.
 * 불변이며 상태 변경은 새 인스턴스를 돌려준다. 지역은 {@link SigunguCode} 로만 참조한다.
 *
 * <h2>알림 기준 시각</h2>
 * 확정된 구독은 {@link #newPoliciesSince()} 이후에 처음 수집된 정책을 다음 알림에서 받는다.
 * 알림 메일을 보내는 데 성공해야 {@link #notified(Instant)} 로 기준 시각이 앞으로 간다.
 * 발송에 실패하면 기준 시각이 그대로라 다음 알림에서 같은 정책을 다시 보낸다.
 */
public class Subscription {

    private final SubscriptionId id;
    private final EmailAddress email;
    private final SigunguCode sigunguCode;
    private final SubscriptionStatus status;
    private final Instant requestedAt;
    private final Instant confirmedAt;
    private final TokenHash confirmTokenHash;
    private final Instant confirmExpiresAt;
    private final Instant lastMailSentAt;
    private final int confirmMailCount;
    /** 이 시각까지 처음 수집된 정책은 알렸다. 아직 알림을 보낸 적이 없으면 {@code null}. */
    private final Instant notifiedUntil;

    private Subscription(SubscriptionId id, EmailAddress email, SigunguCode sigunguCode,
                         SubscriptionStatus status, Instant requestedAt, Instant confirmedAt,
                         TokenHash confirmTokenHash, Instant confirmExpiresAt,
                         Instant lastMailSentAt, int confirmMailCount, Instant notifiedUntil) {
        if (email == null || sigunguCode == null || status == null || requestedAt == null
                || confirmTokenHash == null || confirmExpiresAt == null) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "구독의 필수 값이 비어 있습니다.");
        }
        if (status == SubscriptionStatus.CONFIRMED && confirmedAt == null) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "확정된 구독에는 확정 시각이 있어야 합니다.");
        }
        if (status != SubscriptionStatus.CONFIRMED && notifiedUntil != null) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "확정되지 않은 구독에는 알림 기록이 있을 수 없습니다.");
        }
        if (confirmMailCount < 0) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "확인 메일 발송 횟수는 0 이상이어야 합니다.");
        }
        this.id = id;
        this.email = email;
        this.sigunguCode = sigunguCode;
        this.status = status;
        this.requestedAt = requestedAt;
        this.confirmedAt = confirmedAt;
        this.confirmTokenHash = confirmTokenHash;
        this.confirmExpiresAt = confirmExpiresAt;
        this.lastMailSentAt = lastMailSentAt;
        this.confirmMailCount = confirmMailCount;
        this.notifiedUntil = notifiedUntil;
    }

    /** 새 신청. 확인 메일 1통을 보내는 것으로 기록한다. */
    public static Subscription request(EmailAddress email, SigunguCode sigunguCode,
                                       TokenHash confirmTokenHash, Instant now, Duration tokenTtl) {
        return new Subscription(null, email, sigunguCode, SubscriptionStatus.PENDING, now, null,
                confirmTokenHash, now.plus(tokenTtl), now, 1, null);
    }

    /** 재구성용 — 저장소 어댑터가 사용한다. */
    public static Subscription reconstitute(SubscriptionId id, EmailAddress email, SigunguCode sigunguCode,
                                            SubscriptionStatus status, Instant requestedAt, Instant confirmedAt,
                                            TokenHash confirmTokenHash, Instant confirmExpiresAt,
                                            Instant lastMailSentAt, int confirmMailCount, Instant notifiedUntil) {
        return new Subscription(id, email, sigunguCode, status, requestedAt, confirmedAt,
                confirmTokenHash, confirmExpiresAt, lastMailSentAt, confirmMailCount, notifiedUntil);
    }

    public boolean isConfirmed() {
        return status == SubscriptionStatus.CONFIRMED;
    }

    /** 확정하지 않은 채 확인 링크의 유효 기간이 지났는가. 확정된 구독은 만료되지 않는다. */
    public boolean isExpired(Instant now) {
        return !isConfirmed() && !now.isBefore(confirmExpiresAt);
    }

    /** 유효 기간 안의 미확정 신청에 확인 메일을 다시 보낸다. 이전 링크는 무효가 된다. */
    public Subscription reissue(TokenHash newTokenHash, Instant now, Duration tokenTtl) {
        requirePending();
        return new Subscription(id, email, sigunguCode, status, requestedAt, null,
                newTokenHash, now.plus(tokenTtl), now, confirmMailCount + 1, null);
    }

    /** 만료된 신청을 같은 행에서 새 신청으로 다시 시작한다. */
    public Subscription restart(TokenHash newTokenHash, Instant now, Duration tokenTtl) {
        requirePending();
        return new Subscription(id, email, sigunguCode, status, now, null,
                newTokenHash, now.plus(tokenTtl), now, 1, null);
    }

    /** 방금 기록한 확인 메일이 실제로는 나가지 못했다. 바로 다시 신청할 수 있게 기록을 되돌린다. */
    public Subscription mailNotSent() {
        requirePending();
        return new Subscription(id, email, sigunguCode, status, requestedAt, null,
                confirmTokenHash, confirmExpiresAt, null, Math.max(0, confirmMailCount - 1), null);
    }

    /** 구독을 확정한다. 이미 확정됐으면 그대로이고, 만료된 신청은 확정할 수 없다. */
    public Subscription confirm(Instant now) {
        if (isConfirmed()) {
            return this;
        }
        if (isExpired(now)) {
            throw new DomainException(ErrorCode.SUBSCRIPTION_LINK_INVALID, "만료된 링크입니다.");
        }
        return new Subscription(id, email, sigunguCode, SubscriptionStatus.CONFIRMED, requestedAt, now,
                confirmTokenHash, confirmExpiresAt, lastMailSentAt, confirmMailCount, null);
    }

    /**
     * 다음 알림에 담을 정책의 기준 시각. 이 시각 <b>이후</b>에 처음 수집된 정책이 대상이다.
     * 알림을 보낸 적이 없으면 확정 시각이다 — 확정 전부터 있던 정책은 알리지 않는다.
     */
    public Instant newPoliciesSince() {
        requireConfirmed();
        return notifiedUntil != null ? notifiedUntil : confirmedAt;
    }

    /**
     * {@code until} 까지 처음 수집된 정책을 알렸다. 기준 시각은 앞으로만 간다 —
     * 지금 기준 시각보다 이르거나 같으면 그대로 돌려준다.
     */
    public Subscription notified(Instant until) {
        requireConfirmed();
        if (!until.isAfter(newPoliciesSince())) {
            return this;
        }
        return new Subscription(id, email, sigunguCode, status, requestedAt, confirmedAt,
                confirmTokenHash, confirmExpiresAt, lastMailSentAt, confirmMailCount, until);
    }

    private void requirePending() {
        if (isConfirmed()) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "이미 확정된 구독입니다.");
        }
    }

    private void requireConfirmed() {
        if (!isConfirmed()) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "확정되지 않은 구독은 알림 대상이 아닙니다.");
        }
    }

    public SubscriptionId id() { return id; }
    public EmailAddress email() { return email; }
    public SigunguCode sigunguCode() { return sigunguCode; }
    public SubscriptionStatus status() { return status; }
    public Instant requestedAt() { return requestedAt; }
    public Instant confirmedAt() { return confirmedAt; }
    public TokenHash confirmTokenHash() { return confirmTokenHash; }
    public Instant confirmExpiresAt() { return confirmExpiresAt; }
    public Instant lastMailSentAt() { return lastMailSentAt; }
    public int confirmMailCount() { return confirmMailCount; }
    public Instant notifiedUntil() { return notifiedUntil; }
}
