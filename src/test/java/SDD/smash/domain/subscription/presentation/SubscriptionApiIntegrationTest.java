package SDD.smash.domain.subscription.presentation;

import SDD.smash.IntegrationTestSupport;
import SDD.smash.domain.address.application.AddressQueryService;
import SDD.smash.domain.address.application.dto.RegionCodeView;
import SDD.smash.domain.subscription.domain.model.ConfirmationMail;
import SDD.smash.domain.subscription.domain.port.SubscriptionMailSender;
import SDD.smash.global.domain.model.SidoCode;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.times;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 구독 신청 → 확정 → 수신 거부를 실제 보안 필터·MySQL 을 거쳐 확인한다.
 * 메일은 보내지 않는다 - 발송 포트를 목으로 대체하고 넘어온 메일에서 토큰을 꺼내 쓴다.
 * <b>Docker 데몬이 떠 있어야 한다.</b>
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "subscription.token-secret=integration-test-secret-0123456789abcdef",
        "subscription.public-base-url=https://api.example.test"
})
class SubscriptionApiIntegrationTest extends IntegrationTestSupport {

    private static final String FRONT_ORIGIN = "http://localhost:5173";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    @Qualifier("dataDBSource")
    private DataSource dataSource;

    @MockitoBean
    private SubscriptionMailSender subscriptionMailSender;

    /** 시군구 시드가 없는 테스트 DB 라 존재 검증과 지역 이름만 대체한다. */
    @MockitoBean
    private AddressQueryService addressQueryService;

    @BeforeEach
    void setUp() {
        jdbc().update("DELETE FROM region_subscription");
        given(addressQueryService.getRegionCode(any())).willReturn(Optional.of(
                new RegionCodeView(SidoCode.of("47"), "경상북도", SigunguCode.of("47170"), "안동시")));
    }

    @Test
    @DisplayName("신청 → 확정 → 수신 거부: 링크를 GET 으로 여는 것만으로는 아무것도 바뀌지 않는다")
    void fullFlowChangesStateOnlyOnPost() throws Exception {
        // 신청 - CSRF 토큰 없는 POST 가 보안 필터에 막히지 않는다
        subscribe("user@example.com").andExpect(status().isAccepted());
        ConfirmationMail mail = sentMails(1).get(0);
        assertThat(statuses()).containsExactly("PENDING");

        // 확정 링크를 연다(메일 스캐너의 미리 열기와 같다) - 확정되지 않는다
        String confirmToken = mail.confirmTokens().value();
        mockMvc.perform(get("/api/subscriptions/confirm").param("token", confirmToken))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("구독 확정하기")))
                .andExpect(content().string(containsString("경상북도 안동시")));
        assertThat(statuses()).containsExactly("PENDING");

        // 버튼(POST)을 눌러야 확정된다
        mockMvc.perform(post("/api/subscriptions/confirm").param("token", confirmToken))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("구독이 확정되었습니다")));
        assertThat(statuses()).containsExactly("CONFIRMED");

        // 수신 거부 링크를 연다 - 해지되지 않는다
        String unsubscribeToken = mail.regions().get(0).unsubscribeToken().value();
        mockMvc.perform(get("/api/subscriptions/unsubscribe").param("token", unsubscribeToken))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("수신 거부하기")));
        assertThat(statuses()).containsExactly("CONFIRMED");

        // 버튼(POST)을 누르면 행이 사라진다
        mockMvc.perform(post("/api/subscriptions/unsubscribe").param("token", unsubscribeToken))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("수신 거부가 완료되었습니다")));
        assertThat(statuses()).isEmpty();

        // 지워진 뒤에는 두 링크 모두 유효하지 않다
        mockMvc.perform(get("/api/subscriptions/confirm").param("token", confirmToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/subscriptions/unsubscribe").param("token", unsubscribeToken))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("두 지역을 한 번에 신청하면 미확정 행 2개와 확인 메일 1통이 생기고, 묶음 링크의 POST 로 둘 다 확정된다")
    void multiRegionRequestCreatesRowsSendsOneMailAndConfirmsAll() throws Exception {
        given(addressQueryService.getRegionCode(SigunguCode.of("46150"))).willReturn(Optional.of(
                new RegionCodeView(SidoCode.of("46"), "전라남도", SigunguCode.of("46150"), "순천시")));

        subscribeRegions("user@example.com", "[\"47170\",\"46150\"]")
                .andExpect(status().isAccepted())
                .andExpect(content().string("{\"accepted\":true}"));

        assertThat(statusBySigungu()).containsExactly("46150=PENDING", "47170=PENDING");
        ConfirmationMail mail = sentMails(1).get(0);
        assertThat(mail.regions()).hasSize(2);
        String bundle = mail.confirmTokens().value();
        assertThat(bundle).contains(".");
        // 행마다 자기 토큰의 해시를 갖는다(UNIQUE 제약 그대로)
        assertThat(jdbc().queryForList("SELECT confirm_token_hash FROM region_subscription", String.class))
                .containsExactlyInAnyOrder(mail.regions().get(0).confirmToken().hash().value(),
                        mail.regions().get(1).confirmToken().hash().value());

        // GET 은 보여 주기만 한다
        mockMvc.perform(get("/api/subscriptions/confirm").param("token", bundle))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("경상북도 안동시, 전라남도 순천시")))
                .andExpect(content().string(containsString("구독 확정하기")));
        assertThat(statusBySigungu()).containsExactly("46150=PENDING", "47170=PENDING");

        // 버튼(POST) 하나로 둘 다 확정된다
        mockMvc.perform(post("/api/subscriptions/confirm").param("token", bundle))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("구독이 확정되었습니다")))
                .andExpect(content().string(containsString("경상북도 안동시, 전라남도 순천시")));
        assertThat(statusBySigungu()).containsExactly("46150=CONFIRMED", "47170=CONFIRMED");

        // 다시 신청해도 메일은 더 나가지 않는다
        subscribeRegions("user@example.com", "[\"47170\",\"46150\"]").andExpect(status().isAccepted());
        sentMails(1);
    }

    @Test
    @DisplayName("없는 지역이 하나라도 섞이면 404 ADDRESS_CODE_NOT_FOUND 이고 저장도 발송도 하지 않는다")
    void unknownRegionAmongSeveralStoresNothing() throws Exception {
        willThrow(new DomainException(ErrorCode.ADDRESS_CODE_NOT_FOUND, "유효하지 않은 시군구 코드"))
                .given(addressQueryService).checkSigunguExistsOrThrow(SigunguCode.of("99999"));

        subscribeRegions("user@example.com", "[\"47170\",\"99999\"]")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADDRESS_CODE_NOT_FOUND"));

        assertThat(statuses()).isEmpty();
        sentMails(0);
    }

    @Test
    @DisplayName("지역이 5곳을 넘으면 400 SUBSCRIPTION_REGION_LIMIT_EXCEEDED 이고 저장도 발송도 하지 않는다")
    void rejectsMoreThanFiveRegions() throws Exception {
        subscribeRegions("user@example.com", "[\"11110\",\"26110\",\"27110\",\"28110\",\"29110\",\"30110\"]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_REGION_LIMIT_EXCEEDED"));

        assertThat(statuses()).isEmpty();
        sentMails(0);
    }

    @Test
    @DisplayName("처음 보는 주소·미확정 주소·확정된 주소의 신청 응답이 상태와 본문까지 같다")
    void respondsIdenticallyForNewPendingAndConfirmedAddress() throws Exception {
        subscribe("pending@example.com").andExpect(status().isAccepted());
        subscribe("confirmed@example.com").andExpect(status().isAccepted());
        String confirmToken = sentMails(2).get(1).confirmTokens().value();
        mockMvc.perform(post("/api/subscriptions/confirm").param("token", confirmToken)).andExpect(status().isOk());

        MvcResult fresh = subscribe("new@example.com").andReturn();
        MvcResult pending = subscribe("pending@example.com").andReturn();
        MvcResult confirmed = subscribe("confirmed@example.com").andReturn();

        assertThat(List.of(fresh, pending, confirmed))
                .allSatisfy(result -> {
                    assertThat(result.getResponse().getStatus()).isEqualTo(202);
                    assertThat(result.getResponse().getContentAsString()).isEqualTo("{\"accepted\":true}");
                    assertThat(result.getResponse().getContentType()).isEqualTo(fresh.getResponse().getContentType());
                });
    }

    @Test
    @DisplayName("재발송 간격 안의 재신청과 확정된 주소의 재신청은 메일을 다시 보내지 않는다")
    void doesNotMailAgainWithinIntervalOrWhenConfirmed() throws Exception {
        subscribe("user@example.com").andExpect(status().isAccepted());
        subscribe("user@example.com").andExpect(status().isAccepted());
        subscribe(" USER@Example.com ").andExpect(status().isAccepted());

        ConfirmationMail mail = sentMails(1).get(0);
        mockMvc.perform(post("/api/subscriptions/confirm").param("token", mail.confirmTokens().value()));
        subscribe("user@example.com").andExpect(status().isAccepted());

        sentMails(1);
        assertThat(statuses()).containsExactly("CONFIRMED");
    }

    @Test
    @DisplayName("확인 메일 발송이 실패하면 502 SUBSCRIPTION_MAIL_SEND_FAILED 이고, 다시 신청하면 메일이 나간다")
    void reportsSendFailureAndAllowsRetry() throws Exception {
        willThrow(new DomainException(ErrorCode.SUBSCRIPTION_MAIL_SEND_FAILED, "메일 발송에 실패했습니다."))
                .willDoNothing()
                .given(subscriptionMailSender).sendConfirmation(any());

        subscribe("user@example.com")
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_MAIL_SEND_FAILED"));
        assertThat(jdbc().queryForList("SELECT last_mail_sent_at FROM region_subscription", Object.class))
                .containsExactly((Object) null);

        subscribe("user@example.com").andExpect(status().isAccepted());

        sentMails(2);
    }

    @Test
    @DisplayName("저장되는 이메일은 정규화된 값이고 토큰은 해시만 남는다")
    void storesNormalizedEmailAndTokenHashOnly() throws Exception {
        subscribe("  Mixed.Case@Example.COM ").andExpect(status().isAccepted());

        ConfirmationMail mail = sentMails(1).get(0);
        assertThat(jdbc().queryForObject("SELECT email FROM region_subscription", String.class))
                .isEqualTo("mixed.case@example.com");
        assertThat(jdbc().queryForObject("SELECT confirm_token_hash FROM region_subscription", String.class))
                .isEqualTo(mail.regions().get(0).confirmToken().hash().value())
                .isNotEqualTo(mail.regions().get(0).confirmToken().value());
    }

    @Test
    @DisplayName("프론트 오리진의 POST 프리플라이트는 구독 경로에서만 허용된다")
    void allowsPostPreflightOnlyOnSubscriptionPaths() throws Exception {
        mockMvc.perform(options("/api/subscriptions")
                        .header("Origin", FRONT_ORIGIN)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", FRONT_ORIGIN))
                .andExpect(header().string("Access-Control-Allow-Methods", containsString("POST")));

        mockMvc.perform(options("/api/detail")
                        .header("Origin", FRONT_ORIGIN)
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("허용하지 않은 오리진의 신청은 거부되고 아무것도 저장하지 않는다")
    void rejectsPostFromUnknownOrigin() throws Exception {
        mockMvc.perform(post("/api/subscriptions")
                        .header("Origin", "https://evil.example")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\",\"sigunguCode\":\"47170\",\"privacyConsent\":true}"))
                .andExpect(status().isForbidden());

        assertThat(statuses()).isEmpty();
    }

    @Test
    @DisplayName("구독 경로의 API 와 화면은 쿠키를 설정하지 않는다(개인정보 처리방침의 '쿠키 미사용'과 맞춘다)")
    void doesNotSetCookiesOnSubscriptionPaths() throws Exception {
        subscribe("user@example.com")
                .andExpect(status().isAccepted())
                .andExpect(header().doesNotExist("Set-Cookie"));
        ConfirmationMail mail = sentMails(1).get(0);
        String confirmToken = mail.confirmTokens().value();
        String unsubscribeToken = mail.regions().get(0).unsubscribeToken().value();

        mockMvc.perform(get("/api/subscriptions/privacy"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Set-Cookie"));
        mockMvc.perform(get("/api/subscriptions/confirm").param("token", confirmToken))
                .andExpect(header().doesNotExist("Set-Cookie"));
        mockMvc.perform(post("/api/subscriptions/confirm").param("token", confirmToken))
                .andExpect(header().doesNotExist("Set-Cookie"));
        mockMvc.perform(get("/api/subscriptions/unsubscribe").param("token", unsubscribeToken))
                .andExpect(header().doesNotExist("Set-Cookie"));
        mockMvc.perform(post("/api/subscriptions/unsubscribe").param("token", unsubscribeToken))
                .andExpect(header().doesNotExist("Set-Cookie"));
    }

    @Test
    @DisplayName("개인정보 동의 없이 신청하면 400 PRIVACY_CONSENT_REQUIRED 이고, 저장도 발송도 하지 않는다")
    void rejectsSubscriptionWithoutPrivacyConsent() throws Exception {
        mockMvc.perform(post("/api/subscriptions")
                        .header("Origin", FRONT_ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\",\"sigunguCode\":\"47170\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRIVACY_CONSENT_REQUIRED"));

        assertThat(statuses()).isEmpty();
        sentMails(0);
    }

    @Test
    @DisplayName("구독 경로 밖의 POST 는 여전히 CSRF 보호에 막힌다")
    void keepsCsrfProtectionElsewhere() throws Exception {
        mockMvc.perform(post("/api/detail")).andExpect(status().isForbidden());
    }

    private org.springframework.test.web.servlet.ResultActions subscribe(String email) throws Exception {
        return mockMvc.perform(post("/api/subscriptions")
                .header("Origin", FRONT_ORIGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"sigunguCode\":\"47170\",\"privacyConsent\":true}"));
    }

    private org.springframework.test.web.servlet.ResultActions subscribeRegions(String email, String codesJson)
            throws Exception {
        return mockMvc.perform(post("/api/subscriptions")
                .header("Origin", FRONT_ORIGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"sigunguCodes\":" + codesJson + ",\"privacyConsent\":true}"));
    }

    /** {@code 시군구=상태} 목록(시군구 순) */
    private List<String> statusBySigungu() {
        return jdbc().queryForList(
                "SELECT CONCAT(sigungu_code, '=', status) FROM region_subscription ORDER BY sigungu_code", String.class);
    }

    /** 지금까지 발송 포트로 넘어온 메일이 정확히 {@code expected} 통인지 확인하고 돌려준다. */
    private List<ConfirmationMail> sentMails(int expected) {
        ArgumentCaptor<ConfirmationMail> captor = ArgumentCaptor.forClass(ConfirmationMail.class);
        then(subscriptionMailSender).should(times(expected)).sendConfirmation(captor.capture());
        return captor.getAllValues();
    }

    private List<String> statuses() {
        return jdbc().queryForList("SELECT status FROM region_subscription", String.class);
    }

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }
}
