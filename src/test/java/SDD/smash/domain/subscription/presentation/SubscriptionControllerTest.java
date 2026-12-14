package SDD.smash.domain.subscription.presentation;

import SDD.smash.domain.subscription.application.SubscriptionService;
import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.PrivacyConsent;
import SDD.smash.domain.subscription.domain.model.SubscriptionRegions;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 구독 신청 API 의 응답 계약. 보안 필터는 끄고(addFilters=false) application Service 는 목으로 대체한다. */
@WebMvcTest(controllers = SubscriptionController.class)
@AutoConfigureMockMvc(addFilters = false)
class SubscriptionControllerTest {

    private static final String SIX_CODES = "[\"11110\",\"26110\",\"27110\",\"28110\",\"29110\",\"30110\"]";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    SubscriptionService subscriptionService;

    private ResultActions subscribe(String json) throws Exception {
        return mockMvc.perform(post("/api/subscriptions").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private String acceptedBody(String json) throws Exception {
        return subscribe(json).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
    }

    @Test
    @DisplayName("신청을 받으면 202 와 함께 정규화한 이메일·시군구로 유스케이스를 부른다")
    void acceptsSubscription() throws Exception {
        subscribe("{\"email\":\" User@Example.com \",\"sigunguCode\":\"47170\",\"privacyConsent\":true}")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.accepted").value(true));

        then(subscriptionService).should().subscribe(EmailAddress.of("user@example.com"),
                SubscriptionRegions.of(SigunguCode.of("47170")), PrivacyConsent.of(true));
    }

    @Test
    @DisplayName("여러 지역을 한 번에 받고, 중복은 하나로 쳐서 신청 순서대로 유스케이스에 넘긴다")
    void acceptsSeveralRegionsCollapsingDuplicates() throws Exception {
        subscribe("{\"email\":\"user@example.com\",\"sigunguCodes\":[\"47170\",\"46150\",\"47170\"],\"privacyConsent\":true}")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.accepted").value(true));

        then(subscriptionService).should().subscribe(EmailAddress.of("user@example.com"),
                SubscriptionRegions.of(SigunguCode.of("47170"), SigunguCode.of("46150")), PrivacyConsent.of(true));
    }

    @Test
    @DisplayName("처음 보는 주소·미확정 주소·확정된 주소의 신청 응답이 상태와 본문까지 같다")
    void respondsIdenticallyForAnyAddress() throws Exception {
        // 유스케이스는 세 경우 모두 반환값 없이 끝난다(SubscriptionServiceTest, SubscriptionApiIntegrationTest).
        // 컨트롤러가 돌려주는 본문은 입력과 무관하게 고정이다.
        String first = acceptedBody("{\"email\":\"new@example.com\",\"sigunguCode\":\"47170\",\"privacyConsent\":true}");
        String second = acceptedBody("{\"email\":\"pending@example.com\",\"sigunguCode\":\"47170\",\"privacyConsent\":true}");
        String third = acceptedBody("{\"email\":\"confirmed@example.com\",\"sigunguCode\":\"47170\",\"privacyConsent\":true}");
        String multi = acceptedBody("{\"email\":\"confirmed@example.com\",\"sigunguCodes\":[\"47170\",\"46150\"],\"privacyConsent\":true}");

        assertThat(first).isEqualTo("{\"accepted\":true}").isEqualTo(second).isEqualTo(third).isEqualTo(multi);
    }

    @Test
    @DisplayName("확인 메일 발송이 실패하면 502 SUBSCRIPTION_MAIL_SEND_FAILED 다")
    void reportsMailSendFailure() throws Exception {
        willThrow(new DomainException(ErrorCode.SUBSCRIPTION_MAIL_SEND_FAILED, "메일 발송에 실패했습니다."))
                .given(subscriptionService).subscribe(any(), any(), any());

        subscribe("{\"email\":\"user@example.com\",\"sigunguCode\":\"47170\",\"privacyConsent\":true}")
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_MAIL_SEND_FAILED"));
    }

    @Test
    @DisplayName("메일 발송 설정이 없으면 503 SUBSCRIPTION_MAIL_UNAVAILABLE 다")
    void reportsMailUnavailable() throws Exception {
        willThrow(new DomainException(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE, "지금은 구독 신청을 받을 수 없습니다."))
                .given(subscriptionService).subscribe(any(), any(), any());

        subscribe("{\"email\":\"user@example.com\",\"sigunguCode\":\"47170\",\"privacyConsent\":true}")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_MAIL_UNAVAILABLE"));
    }

    @Test
    @DisplayName("개인정보 수집·이용 동의가 없으면 400 PRIVACY_CONSENT_REQUIRED 이고 유스케이스를 부르지 않는다")
    void rejectsMissingPrivacyConsent() throws Exception {
        subscribe("{\"email\":\"user@example.com\",\"sigunguCode\":\"47170\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRIVACY_CONSENT_REQUIRED"));
        subscribe("{\"email\":\"user@example.com\",\"sigunguCode\":\"47170\",\"privacyConsent\":false}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRIVACY_CONSENT_REQUIRED"));

        then(subscriptionService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("동의하지 않았으면 이메일 형식·지역 수보다 동의 누락을 먼저 알린다")
    void checksConsentBeforeEmailFormat() throws Exception {
        subscribe("{\"email\":\"not-an-email\",\"sigunguCode\":\"47170\",\"privacyConsent\":false}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRIVACY_CONSENT_REQUIRED"));
        subscribe("{\"email\":\"not-an-email\",\"sigunguCodes\":" + SIX_CODES + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRIVACY_CONSENT_REQUIRED"));
    }

    @Test
    @DisplayName("이메일 형식이 틀리면 400 EMAIL_NOT_VALID 이고 유스케이스를 부르지 않는다(지역 수보다 먼저 본다)")
    void rejectsMalformedEmail() throws Exception {
        subscribe("{\"email\":\"not-an-email\",\"sigunguCode\":\"47170\",\"privacyConsent\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VALID"));
        subscribe("{\"email\":\"not-an-email\",\"sigunguCodes\":" + SIX_CODES + ",\"privacyConsent\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VALID"));

        then(subscriptionService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("중복을 뺀 지역이 5곳을 넘으면 400 SUBSCRIPTION_REGION_LIMIT_EXCEEDED 이고 유스케이스를 부르지 않는다")
    void rejectsMoreThanFiveRegions() throws Exception {
        subscribe("{\"email\":\"user@example.com\",\"sigunguCodes\":" + SIX_CODES + ",\"privacyConsent\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_REGION_LIMIT_EXCEEDED"));
        // 지역 수를 코드 형식보다 먼저 본다
        subscribe("{\"email\":\"user@example.com\",\"sigunguCodes\":[\"abc\",\"26110\",\"27110\",\"28110\",\"29110\",\"30110\"],"
                + "\"privacyConsent\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_REGION_LIMIT_EXCEEDED"));

        then(subscriptionService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("중복이 섞여 6개여도 서로 다른 지역이 5곳이면 받는다")
    void acceptsFiveDistinctRegionsWithDuplicates() throws Exception {
        subscribe("{\"email\":\"user@example.com\",\"sigunguCodes\":[\"11110\",\"26110\",\"27110\",\"28110\",\"29110\",\"11110\"],"
                + "\"privacyConsent\":true}")
                .andExpect(status().isAccepted());
    }

    @Test
    @DisplayName("필수 값이 비면 400 VALIDATION_FAILED 다")
    void rejectsMissingFields() throws Exception {
        subscribe("{\"email\":\"\",\"sigunguCode\":\"47170\",\"privacyConsent\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        subscribe("{\"email\":\"user@example.com\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        then(subscriptionService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("sigunguCode 와 sigunguCodes 가 둘 다 오거나 둘 다 없으면 400 VALIDATION_FAILED 다")
    void requiresExactlyOneRegionField() throws Exception {
        // 둘 다
        subscribe("{\"email\":\"user@example.com\",\"sigunguCode\":\"47170\",\"sigunguCodes\":[\"46150\"],\"privacyConsent\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        // 둘 다 없음
        subscribe("{\"email\":\"user@example.com\",\"privacyConsent\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        // 빈 값·빈 배열은 없는 것으로 본다
        subscribe("{\"email\":\"user@example.com\",\"sigunguCode\":\" \",\"sigunguCodes\":[],\"privacyConsent\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        // 배열 안의 빈 코드
        subscribe("{\"email\":\"user@example.com\",\"sigunguCodes\":[\"47170\",\"\"],\"privacyConsent\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        then(subscriptionService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("한쪽 필드가 비어 있으면 다른 쪽만 보낸 것으로 본다")
    void treatsBlankFieldAsAbsent() throws Exception {
        subscribe("{\"email\":\"user@example.com\",\"sigunguCode\":\"\",\"sigunguCodes\":[\"46150\"],\"privacyConsent\":true}")
                .andExpect(status().isAccepted());

        then(subscriptionService).should().subscribe(EmailAddress.of("user@example.com"),
                SubscriptionRegions.of(SigunguCode.of("46150")), PrivacyConsent.of(true));
    }

    @Test
    @DisplayName("본문이 JSON 이 아니면 400 MALFORMED_JSON 다")
    void rejectsMalformedJson() throws Exception {
        subscribe("{not json")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_JSON"));
    }

    @Test
    @DisplayName("시군구 코드 형식이 틀리거나 존재하지 않으면 404 ADDRESS_CODE_NOT_FOUND 다")
    void rejectsUnknownSigungu() throws Exception {
        subscribe("{\"email\":\"user@example.com\",\"sigunguCode\":\"abc\",\"privacyConsent\":true}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADDRESS_CODE_NOT_FOUND"));
        subscribe("{\"email\":\"user@example.com\",\"sigunguCodes\":[\"47170\",\"abc\"],\"privacyConsent\":true}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADDRESS_CODE_NOT_FOUND"));
        then(subscriptionService).shouldHaveNoInteractions();

        willThrow(new DomainException(ErrorCode.ADDRESS_CODE_NOT_FOUND, "유효하지 않은 시군구 코드"))
                .given(subscriptionService).subscribe(any(), any(), any());
        subscribe("{\"email\":\"user@example.com\",\"sigunguCode\":\"99999\",\"privacyConsent\":true}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADDRESS_CODE_NOT_FOUND"));
        subscribe("{\"email\":\"user@example.com\",\"sigunguCodes\":[\"47170\",\"99999\"],\"privacyConsent\":true}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADDRESS_CODE_NOT_FOUND"));
    }
}
