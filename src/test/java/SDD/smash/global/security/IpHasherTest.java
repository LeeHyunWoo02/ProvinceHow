package SDD.smash.global.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class IpHasherTest {

    private static final String IP = "198.51.100.23";

    @Test
    @DisplayName("같은 비밀키면 같은 IP 는 항상 같은 값이고, 값에 IP 원문이 드러나지 않는다")
    void hashesDeterministicallyWithoutExposingIp() {
        String first = IpHasher.of("secret-a").hash(IP);
        String second = IpHasher.of("secret-a").hash(IP);

        assertThat(first).isEqualTo(second).matches("[0-9a-f]{64}").doesNotContain(IP);
        assertThat(IpHasher.of("secret-a").hash("198.51.100.24")).isNotEqualTo(first);
    }

    @Test
    @DisplayName("비밀키가 다르면 같은 IP 도 다른 값이 된다")
    void dependsOnSecret() {
        assertThat(IpHasher.of("secret-a").hash(IP)).isNotEqualTo(IpHasher.of("secret-b").hash(IP));
    }

    @Test
    @DisplayName("비밀키가 비어 있어도 해시한다 - 프로세스 임의 키를 만들고 WARN 을 남긴다")
    void fallsBackToEphemeralKeyWhenSecretIsBlank(CapturedOutput output) {
        IpHasher blank = IpHasher.of("  ");
        IpHasher missing = IpHasher.of(null);

        assertThat(blank.hash(IP)).matches("[0-9a-f]{64}").isEqualTo(blank.hash(IP));
        // 인스턴스(=프로세스)마다 키가 달라 재시작하면 같은 IP 가 다른 키로 바뀐다
        assertThat(missing.hash(IP)).isNotEqualTo(blank.hash(IP));
        assertThat(output.getOut()).contains("WARN").contains("RATE_LIMIT_SECRET");
    }

    @Test
    @DisplayName("비밀키가 있으면 WARN 을 남기지 않는다")
    void doesNotWarnWhenSecretIsSet(CapturedOutput output) {
        IpHasher.of("secret-a");

        assertThat(output.getOut()).doesNotContain("RATE_LIMIT_SECRET");
    }
}
