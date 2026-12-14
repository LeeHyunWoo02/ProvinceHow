package SDD.smash.domain.subscription.presentation;

import SDD.smash.IntegrationTestSupport;
import SDD.smash.domain.address.application.AddressQueryService;
import SDD.smash.domain.subscription.domain.port.SubscriptionMailSender;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SMTP 설정이 하나도 없는 상태(로컬·테스트·업체 선정 전 운영)의 동작을 확인한다.
 * 컨텍스트가 뜨고, 구독 신청은 조용히 성공하지 않고 503 으로 알린다. <b>Docker 데몬이 떠 있어야 한다.</b>
 */
@AutoConfigureMockMvc
class SubscriptionWithoutMailIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private Environment environment;

    /** 대체하지 않은 실제 발송 어댑터 */
    @Autowired
    private SubscriptionMailSender subscriptionMailSender;

    @Autowired
    @Qualifier("dataDBSource")
    private DataSource dataSource;

    /** 시군구 시드가 없는 테스트 DB 라 존재 검증만 대체한다. */
    @MockitoBean
    private AddressQueryService addressQueryService;

    @Test
    @DisplayName("SMTP 설정이 없어도 컨텍스트가 뜨고, 발송 포트는 보낼 수 없음을 알린다")
    void contextStartsWithoutSmtpSettings() {
        assertThat(environment.getProperty("mail.host")).isEmpty();

        assertThatThrownBy(subscriptionMailSender::ensureAvailable)
                .isInstanceOf(DomainException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE);
    }

    @Test
    @DisplayName("SMTP 설정이 없으면 구독 신청은 503 SUBSCRIPTION_MAIL_UNAVAILABLE 이고 이메일을 저장하지 않는다")
    void subscribeAnswers503AndStoresNothing() throws Exception {
        mockMvc.perform(post("/api/subscriptions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nomail@example.com\",\"sigunguCode\":\"47170\",\"privacyConsent\":true}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_MAIL_UNAVAILABLE"));

        Integer rows = new JdbcTemplate(dataSource).queryForObject(
                "SELECT COUNT(*) FROM region_subscription WHERE email = 'nomail@example.com'", Integer.class);
        assertThat(rows).isZero();
    }

    @Test
    @DisplayName("여러 지역 신청도 SMTP 설정이 없으면 503 SUBSCRIPTION_MAIL_UNAVAILABLE 이고 어느 지역도 저장하지 않는다")
    void multiRegionSubscribeAnswers503AndStoresNothing() throws Exception {
        mockMvc.perform(post("/api/subscriptions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nomail-multi@example.com\",\"sigunguCodes\":[\"47170\",\"46150\"],"
                                + "\"privacyConsent\":true}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_MAIL_UNAVAILABLE"));

        Integer rows = new JdbcTemplate(dataSource).queryForObject(
                "SELECT COUNT(*) FROM region_subscription WHERE email = 'nomail-multi@example.com'", Integer.class);
        assertThat(rows).isZero();
    }
}
