package SDD.smash.domain.subscription.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 수신 거부 링크에 실리는 토큰. {@code <구독 ID>.<서명>} 형태다.
 *
 * <p>수신 거부 링크는 이후의 모든 메일에 다시 실려야 해서, 한 번만 원문을 볼 수 있는 난수 대신
 * 서버 비밀키 서명을 쓴다. 저장하는 값이 없고 비밀키 없이는 만들 수 없다.
 */
public record UnsubscribeToken(SubscriptionId subscriptionId, String signature) {

    private static final Pattern FORMAT = Pattern.compile("^([1-9][0-9]{0,17})\\.([A-Za-z0-9_-]{43})$");

    public static Optional<UnsubscribeToken> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        Matcher matcher = FORMAT.matcher(raw);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        return Optional.of(new UnsubscribeToken(
                SubscriptionId.of(Long.parseLong(matcher.group(1))), matcher.group(2)));
    }

    public String value() {
        return subscriptionId.value() + "." + signature;
    }

    /** 서명 비교. 걸린 시간으로 서명을 추측할 수 없도록 상수 시간으로 비교한다. */
    public boolean matches(String expectedSignature) {
        return expectedSignature != null && MessageDigest.isEqual(
                signature.getBytes(StandardCharsets.US_ASCII),
                expectedSignature.getBytes(StandardCharsets.US_ASCII));
    }

    @Override
    public String toString() {
        return "UnsubscribeToken[" + subscriptionId.value() + ".***]";
    }
}
