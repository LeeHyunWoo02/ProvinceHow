package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 구독 확정 링크에 실리는 토큰 원문. 256비트 난수를 base64url 로 적은 43자다.
 *
 * <p>원문은 메일에만 실리고 저장하지 않는다. 저장소에는 {@link #hash()} 만 남으므로
 * DB 가 유출돼도 링크를 만들 수 없다.
 */
public record SubscriptionToken(String value) {

    private static final int RANDOM_BYTES = 32;
    private static final Pattern FORMAT = Pattern.compile("^[A-Za-z0-9_-]{43}$");

    public SubscriptionToken {
        if (value == null || !FORMAT.matcher(value).matches()) {
            throw new DomainException(ErrorCode.SUBSCRIPTION_LINK_INVALID, "유효하지 않은 링크입니다.");
        }
    }

    /** 난수원은 호출부가 넘긴다. 도메인이 난수 생성기를 직접 쥐지 않기 위해서다. */
    public static SubscriptionToken issue(SecureRandom random) {
        byte[] bytes = new byte[RANDOM_BYTES];
        random.nextBytes(bytes);
        return new SubscriptionToken(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
    }

    /** 링크로 들어온 문자열을 토큰으로 읽는다. 형식이 다르면 empty. */
    public static Optional<SubscriptionToken> parse(String raw) {
        if (raw == null || !FORMAT.matcher(raw).matches()) {
            return Optional.empty();
        }
        return Optional.of(new SubscriptionToken(raw));
    }

    public TokenHash hash() {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));
            return new TokenHash(HexFormat.of().formatHex(digest));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 을 쓸 수 없습니다.", e);
        }
    }

    /** 원문이 로그에 찍히지 않게 한다. */
    @Override
    public String toString() {
        return "SubscriptionToken[***]";
    }
}
