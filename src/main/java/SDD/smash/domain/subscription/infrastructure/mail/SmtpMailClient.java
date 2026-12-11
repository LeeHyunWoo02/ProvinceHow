package SDD.smash.domain.subscription.infrastructure.mail;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import SDD.smash.global.metrics.MailMetrics;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SMTP 발송기. 메일 종류와 무관하게 한 통을 보내고 결과를 메트릭·로그로 남긴다.
 *
 * <p>업체를 환경변수만으로 바꿀 수 있도록 특정 업체 SDK 가 아니라 {@link JavaMailSender} 를 쓴다.
 * {@code spring.mail.*} 자동 설정은 쓰지 않고 발송기를 이 클래스 안에서 만든다 - 빈으로 등록하면
 * 액추에이터가 SMTP 접속을 헬스 체크에 넣어, 메일 서버 장애가 앱 전체의 DOWN 이 되기 때문이다.
 *
 * <p>host 나 from 이 비어 있으면 발송기를 만들지 않는다. 그 상태에서도 애플리케이션은 기동한다.
 * 실패해도 재시도하지 않는다.
 */
@Component
@Slf4j
public class SmtpMailClient {

    private static final String SENDER_NAME = "지방어때";

    private final JavaMailSender mailSender;
    private final String from;
    private final MailMetrics mailMetrics;

    @Autowired
    public SmtpMailClient(@Value("${mail.host}") String host,
                          @Value("${mail.port}") int port,
                          @Value("${mail.username}") String username,
                          @Value("${mail.password}") String password,
                          @Value("${mail.from}") String from,
                          @Value("${mail.encryption}") String encryption,
                          @Value("${mail.connect-timeout-ms}") int connectTimeoutMs,
                          @Value("${mail.timeout-ms}") int timeoutMs,
                          MailMetrics mailMetrics) {
        this(isBlank(host) || isBlank(from)
                        ? null
                        : createSender(host.strip(), port, username, password, encryption, connectTimeoutMs, timeoutMs),
                from, mailMetrics);
    }

    /** 테스트에서 발송기를 대체하기 위한 생성자. */
    SmtpMailClient(JavaMailSender mailSender, String from, MailMetrics mailMetrics) {
        this.mailSender = mailSender;
        this.from = (from == null) ? "" : from.strip();
        this.mailMetrics = mailMetrics;
    }

    public boolean isConfigured() {
        return mailSender != null;
    }

    /**
     * 메일을 보낸다. 설정이 없으면 {@code SUBSCRIPTION_MAIL_UNAVAILABLE},
     * 발송에 실패하면 {@code SUBSCRIPTION_MAIL_SEND_FAILED} 를 던진다.
     */
    public void send(OutgoingMail mail) {
        if (!isConfigured()) {
            mailMetrics.skipped(mail.type());
            throw new DomainException(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE, "지금은 메일을 보낼 수 없습니다.");
        }
        try {
            mailSender.send(toMimeMessage(mail));
        } catch (MailException | MessagingException | UnsupportedEncodingException e) {
            mailMetrics.failure(mail.type());
            // SMTP 오류 문구에는 받는 주소가 그대로 들어오는 일이 많다. 예외 객체를 통째로 찍지 않고 주소를 가린 문구만 남긴다.
            log.error("[mail] 발송 실패 type={}, to={}, cause={}: {}",
                    mail.type(), mail.to().masked(), e.getClass().getSimpleName(), maskedMessage(e, mail));
            throw new DomainException(ErrorCode.SUBSCRIPTION_MAIL_SEND_FAILED, "메일 발송에 실패했습니다.");
        }
        mailMetrics.success(mail.type());
    }

    private static String maskedMessage(Exception e, OutgoingMail mail) {
        String message = String.valueOf(e.getMessage());
        return Pattern.compile(Pattern.quote(mail.to().value()), Pattern.CASE_INSENSITIVE)
                .matcher(message).replaceAll(Matcher.quoteReplacement(mail.to().masked()));
    }

    private MimeMessage toMimeMessage(OutgoingMail mail) throws MessagingException, UnsupportedEncodingException {
        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
        helper.setFrom(new InternetAddress(from, SENDER_NAME, StandardCharsets.UTF_8.name()));
        helper.setTo(mail.to().value());
        helper.setSubject(mail.subject());
        helper.setText(mail.text(), false);
        // 메일 클라이언트의 "수신 거부" 버튼이 쓰는 헤더(RFC 2369 / RFC 8058 원클릭).
        // 해지할 대상이 하나로 정해지지 않는 메일(지역이 여럿인 알림)은 주소가 없어 붙이지 않는다.
        if (mail.unsubscribeUrl() != null) {
            message.setHeader("List-Unsubscribe", "<" + mail.unsubscribeUrl() + ">");
            message.setHeader("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
        }
        return message;
    }

    private static JavaMailSender createSender(String host, int port, String username, String password,
                                               String encryption, int connectTimeoutMs, int timeoutMs) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(port);
        sender.setDefaultEncoding(StandardCharsets.UTF_8.name());

        Properties props = sender.getJavaMailProperties();
        if (!isBlank(username)) {
            sender.setUsername(username.strip());
            sender.setPassword(password);
            props.put("mail.smtp.auth", "true");
        }
        // STARTTLS(587) | SSL(465) | NONE. 알 수 없는 값은 가장 흔한 STARTTLS 로 본다.
        String mode = isBlank(encryption) ? "STARTTLS" : encryption.strip().toUpperCase();
        if ("SSL".equals(mode)) {
            props.put("mail.smtp.ssl.enable", "true");
        } else if (!"NONE".equals(mode)) {
            props.put("mail.smtp.starttls.enable", "true");
            props.put("mail.smtp.starttls.required", "true");
        }
        // 요청 스레드에서 보내므로 SMTP 서버가 느릴 때 오래 붙잡히지 않게 한다.
        props.put("mail.smtp.connectiontimeout", String.valueOf(connectTimeoutMs));
        props.put("mail.smtp.timeout", String.valueOf(timeoutMs));
        props.put("mail.smtp.writetimeout", String.valueOf(timeoutMs));
        return sender;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
