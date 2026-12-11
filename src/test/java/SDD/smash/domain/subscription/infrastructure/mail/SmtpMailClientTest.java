package SDD.smash.domain.subscription.infrastructure.mail;

import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import SDD.smash.global.metrics.MailMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;

/** 실제 SMTP 서버에는 붙지 않는다. {@link JavaMailSender} 를 목으로 대체한다. */
@ExtendWith(OutputCaptureExtension.class)
class SmtpMailClientTest {

    private static final String UNSUBSCRIBE_URL = "https://api.example.com/api/subscriptions/unsubscribe?token=1.x";

    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final MailMetrics metrics = new MailMetrics(registry);
    private final JavaMailSender javaMailSender = mock(JavaMailSender.class);

    private static OutgoingMail mail() {
        return new OutgoingMail("confirmation", EmailAddress.of("gildong@example.com"),
                "[지방어때] 제목", "본문입니다", UNSUBSCRIBE_URL);
    }

    private SmtpMailClient configuredClient() {
        given(javaMailSender.createMimeMessage()).willReturn(new MimeMessage(Session.getInstance(new Properties())));
        return new SmtpMailClient(javaMailSender, "no-reply@example.com", metrics);
    }

    @Test
    @DisplayName("보내는 주소·받는 주소·제목·본문과 수신 거부 헤더를 채워 보내고 성공을 센다")
    void sendsMessageWithUnsubscribeHeaders() throws Exception {
        SmtpMailClient client = configuredClient();

        client.send(mail());

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        then(javaMailSender).should().send(captor.capture());
        MimeMessage message = captor.getValue();
        InternetAddress from = (InternetAddress) message.getFrom()[0];
        assertThat(from.getAddress()).isEqualTo("no-reply@example.com");
        assertThat(from.getPersonal()).isEqualTo("지방어때");
        assertThat(((InternetAddress) message.getAllRecipients()[0]).getAddress()).isEqualTo("gildong@example.com");
        assertThat(message.getSubject()).isEqualTo("[지방어때] 제목");
        assertThat(message.getContent()).isEqualTo("본문입니다");
        assertThat(message.getHeader("List-Unsubscribe")[0]).isEqualTo("<" + UNSUBSCRIBE_URL + ">");
        assertThat(message.getHeader("List-Unsubscribe-Post")[0]).isEqualTo("List-Unsubscribe=One-Click");
        assertThat(count("success")).isEqualTo(1.0d);
        assertThat(count("failure")).isZero();
    }

    @Test
    @DisplayName("수신 거부 주소가 없는 메일은 수신 거부 헤더 없이 보낸다")
    void omitsUnsubscribeHeadersWhenUrlMissing() throws Exception {
        SmtpMailClient client = configuredClient();

        client.send(new OutgoingMail("new_policy", EmailAddress.of("gildong@example.com"),
                "[지방어때] 제목", "본문입니다", null));

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        then(javaMailSender).should().send(captor.capture());
        assertThat(captor.getValue().getHeader("List-Unsubscribe")).isNull();
        assertThat(captor.getValue().getHeader("List-Unsubscribe-Post")).isNull();
    }

    @Test
    @DisplayName("발송이 실패하면 재시도 없이 실패를 세고 SUBSCRIPTION_MAIL_SEND_FAILED 를 던진다")
    void translatesSendFailureWithoutRetry() {
        SmtpMailClient client = configuredClient();
        willThrow(new MailSendException("smtp down")).given(javaMailSender).send(any(MimeMessage.class));

        assertThatThrownBy(() -> client.send(mail()))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_MAIL_SEND_FAILED);

        // 한 번만 시도한다
        then(javaMailSender).should().send(any(MimeMessage.class));
        assertThat(count("failure")).isEqualTo(1.0d);
        assertThat(count("success")).isZero();
    }

    @Test
    @DisplayName("발송 실패 로그에 받는 주소 전체가 남지 않는다 - SMTP 오류 문구에 주소가 들어 있어도 가린다")
    void doesNotLogFullRecipientAddress(CapturedOutput output) {
        SmtpMailClient client = configuredClient();
        willThrow(new MailSendException("550 5.1.1 <Gildong@example.com>: Recipient address rejected"))
                .given(javaMailSender).send(any(MimeMessage.class));

        assertThatThrownBy(() -> client.send(mail())).isInstanceOf(DomainException.class);

        assertThat(output.getAll())
                .contains("[mail] 발송 실패")
                .contains("g***@example.com")
                .doesNotContainIgnoringCase("gildong@example.com");
    }

    @Test
    @DisplayName("발송기가 없으면 시도하지 않고 건너뜀을 세고 SUBSCRIPTION_MAIL_UNAVAILABLE 를 던진다")
    void skipsWhenNotConfigured() {
        SmtpMailClient client = new SmtpMailClient(null, "", metrics);

        assertThat(client.isConfigured()).isFalse();
        assertThatThrownBy(() -> client.send(mail()))
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE);
        assertThat(count("skipped")).isEqualTo(1.0d);
        assertThat(count("failure")).isZero();
    }

    @Test
    @DisplayName("host 나 from 이 비어 있으면 발송기를 만들지 않고, 둘 다 있으면 만든다")
    void buildsSenderOnlyWhenHostAndFromPresent() {
        assertThat(client("", "no-reply@example.com").isConfigured()).isFalse();
        assertThat(client("smtp.example.com", " ").isConfigured()).isFalse();
        assertThat(client("smtp.example.com", "no-reply@example.com").isConfigured()).isTrue();
    }

    private SmtpMailClient client(String host, String from) {
        return new SmtpMailClient(host, 587, "", "", from, "STARTTLS", 1000, 1000, metrics);
    }

    private double count(String outcome) {
        Counter counter = registry.find("smash.mail.sends")
                .tag("type", "confirmation").tag("outcome", outcome).counter();
        return counter == null ? 0.0d : counter.count();
    }
}
