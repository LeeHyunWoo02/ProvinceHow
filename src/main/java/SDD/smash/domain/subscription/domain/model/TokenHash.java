package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;

import java.util.regex.Pattern;

/** 확인 토큰의 SHA-256 해시(16진수 64자). 저장소에는 원문이 아니라 이 값만 남는다. */
public record TokenHash(String value) {

    private static final Pattern FORMAT = Pattern.compile("^[0-9a-f]{64}$");

    public TokenHash {
        if (value == null || !FORMAT.matcher(value).matches()) {
            throw new DomainException(ErrorCode.SUBSCRIPTION_LINK_INVALID, "유효하지 않은 토큰 해시입니다.");
        }
    }

    public static TokenHash of(String value) {
        return new TokenHash(value);
    }
}
