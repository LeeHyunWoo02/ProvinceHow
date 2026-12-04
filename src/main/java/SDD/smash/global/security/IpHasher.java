package SDD.smash.global.security;

import lombok.extern.slf4j.Slf4j;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * IP 를 HMAC-SHA256 으로 바꾼다. Redis 키와 로그에는 이 값만 남기고 IP 원문은 남기지 않는다.
 *
 * <p>비밀키가 비어 있어도 해시를 건너뛰지 않는다(건너뛰면 요청 제한이 조용히 꺼진다).
 * 그때는 이 프로세스에서만 쓰는 임의 키를 만든다. 재시작하면 키가 바뀌어 카운터가 사실상 초기화된다.
 */
@Slf4j
public final class IpHasher {

    private static final String ALGORITHM = "HmacSHA256";
    private static final int EPHEMERAL_KEY_BYTES = 32;

    private final SecretKeySpec key;

    private IpHasher(byte[] keyBytes) {
        this.key = new SecretKeySpec(keyBytes, ALGORITHM);
        hash("startup-check");   // 알고리즘·키 문제를 요청 시점이 아니라 기동 시점에 드러낸다
    }

    public static IpHasher of(String secret) {
        if (secret == null || secret.isBlank()) {
            byte[] ephemeral = new byte[EPHEMERAL_KEY_BYTES];
            new SecureRandom().nextBytes(ephemeral);
            log.warn("[ratelimit] ratelimit.secret(RATE_LIMIT_SECRET) 이 비어 있어 이 프로세스에서만 쓰는 임의 키로 "
                    + "IP 를 해시합니다. 요청 제한은 동작하지만 재시작하면 카운터가 사실상 초기화됩니다.");
            return new IpHasher(ephemeral);
        }
        return new IpHasher(secret.getBytes(StandardCharsets.UTF_8));
    }

    /** 64자 소문자 16진수 */
    public String hash(String ip) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(ip.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("IP 해시에 실패했습니다.", e);
        }
    }
}
