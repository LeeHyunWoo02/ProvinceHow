package SDD.smash.global.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 메일 발송 결과를 세는 계측기.
 *
 * <p>발송 실패는 재시도하지 않고 버리므로, 얼마나 실패하는지는 이 값으로만 알 수 있다.
 *
 * <p>메트릭: {@code smash_mail_sends_total{type, outcome}} (outcome = success|failure|skipped)
 *
 * <p>태그 키는 {@code type}, {@code outcome} 두 개로 고정한다({@link ExternalApiMetrics} 와 같은 이유).
 * {@code type} 은 메일 종류다: {@code confirmation}, {@code new_policy}. 수신자 주소 같은 값은 태그에 넣지 않는다.
 */
@Component
@RequiredArgsConstructor
public class MailMetrics {

    private static final String SENDS = "smash.mail.sends";
    private static final String DESCRIPTION = "메일 발송 횟수. outcome=success|failure|skipped";

    private final MeterRegistry registry;

    public void success(String type) {
        count(type, "success");
    }

    public void failure(String type) {
        count(type, "failure");
    }

    /** 발송 설정이 없어 <b>보내려는 시도 자체를 하지 않은</b> 경우. 실패와 구분한다. */
    public void skipped(String type) {
        count(type, "skipped");
    }

    private void count(String type, String outcome) {
        Counter.builder(SENDS)
                .description(DESCRIPTION)
                .tag("type", type)
                .tag("outcome", outcome)
                .register(registry)
                .increment();
    }
}
