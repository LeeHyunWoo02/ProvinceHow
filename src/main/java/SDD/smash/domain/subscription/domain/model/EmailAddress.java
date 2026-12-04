package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 구독자 이메일 주소. 앞뒤 공백을 떼고 소문자로 정규화한 값만 존재한다.
 *
 * <p>ASCII 주소만 받는다. 제어 문자·공백이 섞인 값은 형식 검사에서 걸러지므로
 * 메일 헤더에 그대로 넣어도 안전하다.
 */
public record EmailAddress(String value) {

    private static final int MAX_LENGTH = 254;
    private static final int MAX_LOCAL_LENGTH = 64;
    private static final Pattern FORMAT = Pattern.compile(
            "^[a-z0-9._%+-]+@[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+$");

    public EmailAddress {
        value = (value == null) ? null : value.strip().toLowerCase(Locale.ROOT);
        if (!isValid(value)) {
            throw new DomainException(ErrorCode.EMAIL_NOT_VALID, "유효하지 않은 이메일 주소입니다.");
        }
    }

    public static EmailAddress of(String raw) {
        return new EmailAddress(raw);
    }

    /** 로그용 표기. 로컬 파트는 첫 글자만 남긴다. */
    public String masked() {
        int at = value.indexOf('@');
        return value.charAt(0) + "***" + value.substring(at);
    }

    /** 실수로 로그에 전체 주소가 찍히지 않게 한다. */
    @Override
    public String toString() {
        return masked();
    }

    private static boolean isValid(String value) {
        return value != null
                && value.length() <= MAX_LENGTH
                && value.indexOf('@') <= MAX_LOCAL_LENGTH
                && FORMAT.matcher(value).matches();
    }
}
