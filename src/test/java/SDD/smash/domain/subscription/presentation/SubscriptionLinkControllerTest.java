package SDD.smash.domain.subscription.presentation;

import SDD.smash.domain.subscription.application.SubscriptionService;
import SDD.smash.domain.subscription.application.dto.LinkState;
import SDD.smash.domain.subscription.application.dto.SubscriptionLinkView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 메일 링크 화면. GET 은 보여주기만 하고 POST 만 상태를 바꾸는지 확인한다. */
@WebMvcTest(controllers = SubscriptionLinkController.class)
@AutoConfigureMockMvc(addFilters = false)
class SubscriptionLinkControllerTest {

    private static final String TOKEN = "t".repeat(43);
    private static final SubscriptionLinkView READY = new SubscriptionLinkView(LinkState.READY, List.of("경상북도 안동시"));
    private static final SubscriptionLinkView DONE = new SubscriptionLinkView(LinkState.DONE, List.of("경상북도 안동시"));

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    SubscriptionService subscriptionService;

    @Test
    @DisplayName("확정 링크를 GET 으로 열면 버튼이 있는 화면만 보여주고 확정하지 않는다")
    void getConfirmShowsButtonWithoutConfirming() throws Exception {
        given(subscriptionService.viewConfirmation(TOKEN)).willReturn(READY);

        mockMvc.perform(get("/api/subscriptions/confirm").param("token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Referrer-Policy", "same-origin"))
                .andExpect(content().string(containsString("지방어때")))
                .andExpect(content().string(containsString("경상북도 안동시")))
                .andExpect(content().string(containsString("<form method=\"post\" action=\"confirm\">")))
                .andExpect(content().string(containsString("name=\"token\" value=\"" + TOKEN + "\"")))
                .andExpect(content().string(containsString("구독 확정하기")))
                .andExpect(content().string(containsString("<a href=\"privacy\">개인정보 처리방침</a>")));

        then(subscriptionService).should(never()).confirm(any());
    }

    @Test
    @DisplayName("확정 화면의 버튼(POST)을 눌러야 확정되고 완료 화면에는 버튼이 없다")
    void postConfirmConfirms() throws Exception {
        given(subscriptionService.confirm(TOKEN)).willReturn(DONE);

        mockMvc.perform(post("/api/subscriptions/confirm").param("token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("구독이 확정되었습니다")))
                .andExpect(content().string(not(containsString("<form"))));

        then(subscriptionService).should().confirm(TOKEN);
    }

    @Test
    @DisplayName("묶음 확정 링크는 토큰을 그대로 넘기고, 화면에 지역을 모두 적으며 버튼 하나로 확정한다")
    void bundleConfirmLinkListsEveryRegion() throws Exception {
        String bundle = TOKEN + "." + "v".repeat(43);
        List<String> names = List.of("경상북도 안동시", "전라남도 순천시");
        given(subscriptionService.viewConfirmation(bundle)).willReturn(new SubscriptionLinkView(LinkState.READY, names));
        given(subscriptionService.confirm(bundle)).willReturn(new SubscriptionLinkView(LinkState.DONE, names));

        mockMvc.perform(get("/api/subscriptions/confirm").param("token", bundle))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("경상북도 안동시, 전라남도 순천시")))
                .andExpect(content().string(containsString("name=\"token\" value=\"" + bundle + "\"")))
                .andExpect(content().string(containsString("구독 확정하기")))
                .andExpect(content().string(containsString("<a href=\"privacy\">개인정보 처리방침</a>")));
        then(subscriptionService).should(never()).confirm(any());

        mockMvc.perform(post("/api/subscriptions/confirm").param("token", bundle))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("구독이 확정되었습니다")))
                .andExpect(content().string(containsString("경상북도 안동시, 전라남도 순천시")))
                .andExpect(content().string(containsString("<a href=\"privacy\">개인정보 처리방침</a>")));
        then(subscriptionService).should().confirm(bundle);
    }

    @Test
    @DisplayName("만료됐거나 잘못된 확정 링크는 404 와 안내 화면이다")
    void invalidConfirmLinkIsNotFoundPage() throws Exception {
        given(subscriptionService.viewConfirmation(any())).willReturn(SubscriptionLinkView.invalid());
        given(subscriptionService.confirm(any())).willReturn(SubscriptionLinkView.invalid());

        mockMvc.perform(get("/api/subscriptions/confirm").param("token", "expired"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(content().string(containsString("유효하지 않은 링크입니다")));
        mockMvc.perform(post("/api/subscriptions/confirm").param("token", "expired"))
                .andExpect(status().isNotFound());
        // 토큰이 아예 없어도 JSON 오류가 아니라 안내 화면이다.
        mockMvc.perform(get("/api/subscriptions/confirm"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("유효하지 않은 링크입니다")));
    }

    @Test
    @DisplayName("수신 거부 링크를 GET 으로 열면 버튼이 있는 화면만 보여주고 해지하지 않는다")
    void getUnsubscribeShowsButtonWithoutUnsubscribing() throws Exception {
        given(subscriptionService.viewUnsubscribe(TOKEN)).willReturn(READY);

        mockMvc.perform(get("/api/subscriptions/unsubscribe").param("token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<form method=\"post\" action=\"unsubscribe\">")))
                .andExpect(content().string(containsString("수신 거부하기")))
                // 로그인이나 추가 입력을 요구하지 않는다 - 보이는 입력란이 없다.
                .andExpect(content().string(not(containsString("type=\"text\""))))
                .andExpect(content().string(not(containsString("type=\"email\""))));

        then(subscriptionService).should(never()).unsubscribe(any());
    }

    @Test
    @DisplayName("수신 거부 POST 는 주소의 토큰만으로도 해지한다(메일 클라이언트의 원클릭 수신 거부)")
    void postUnsubscribeWithQueryTokenUnsubscribes() throws Exception {
        given(subscriptionService.unsubscribe(TOKEN)).willReturn(DONE);

        mockMvc.perform(post("/api/subscriptions/unsubscribe?token=" + TOKEN)
                        .contentType("application/x-www-form-urlencoded")
                        .content("List-Unsubscribe=One-Click"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("수신 거부가 완료되었습니다")))
                .andExpect(content().string(containsString("<strong>경상북도 안동시</strong> 알림 구독을 해지")));

        then(subscriptionService).should().unsubscribe(TOKEN);
    }

    @Test
    @DisplayName("화면에 넣는 바깥 값은 이스케이프한다")
    void escapesUntrustedValues() throws Exception {
        String evil = "\"><script>alert(1)</script>";
        given(subscriptionService.viewConfirmation(evil))
                .willReturn(new SubscriptionLinkView(LinkState.READY, List.of("<b>안동</b>")));

        mockMvc.perform(get("/api/subscriptions/confirm").param("token", evil))
                .andExpect(content().string(not(containsString("<script>"))))
                .andExpect(content().string(not(containsString("<b>안동</b>"))))
                .andExpect(content().string(containsString("&lt;b&gt;안동&lt;/b&gt;")));
    }
}
