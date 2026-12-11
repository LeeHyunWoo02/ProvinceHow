package SDD.smash.domain.subscription.infrastructure.token;

import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.port.UnsubscribeSigner;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;

/**
 * 수신 거부 토큰 서명. 서버 비밀키로 (구독 ID, 이메일, 시군구)를 HMAC-SHA256 한다.
 *
 * <p>이메일과 시군구를 함께 묶어, ID 가 같더라도 다른 구독에는 서명이 맞지 않게 한다.
 * 비밀키를 바꾸면 이미 보낸 메일의 수신 거부 링크가 전부 무효가 된다.
 */
@Component
public class HmacUnsubscribeSigner implements UnsubscribeSigner {

    static final int MIN_SECRET_LENGTH = 32;
    private static final String ALGORITHM = "HmacSHA256";

    private final byte[] secret;

    public HmacUnsubscribeSigner(@Value("${subscription.token-secret}") String secret) {
        this.secret = (secret == null) ? new byte[0] : secret.strip().getBytes(StandardCharsets.UTF_8);
    }

    /** 비밀키가 없거나 짧으면 서명하지 않는다. 추측 가능한 링크를 만들지 않기 위해서다. */
    public boolean isConfigured() {
        return secret.length >= MIN_SECRET_LENGTH;
    }

    @Override
    public String sign(Subscription subscription) {
        if (!isConfigured()) {
            throw new DomainException(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE, "구독 기능이 설정되지 않았습니다.");
        }
        String payload = "unsubscribe:" + subscription.id().value()
                + ":" + subscription.email().value()
                + ":" + subscription.sigunguCode().value();
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 을 쓸 수 없습니다.", e);
        }
    }
}
