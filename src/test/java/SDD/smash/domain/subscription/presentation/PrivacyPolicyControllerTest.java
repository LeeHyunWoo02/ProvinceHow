package SDD.smash.domain.subscription.presentation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = PrivacyPolicyController.class)
@AutoConfigureMockMvc(addFilters = false)
@TestPropertySource(properties = {
        "subscription.privacy.officer-name=홍길동",
        "subscription.privacy.contact-email=privacy@example.com"
})
class PrivacyPolicyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("GET /api/subscriptions/privacy 는 설정한 보호책임자를 담은 처리방침 HTML 을 돌려준다")
    void servesPrivacyPolicy() throws Exception {
        mockMvc.perform(get("/api/subscriptions/privacy"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(header().string("Cache-Control", containsString("max-age=3600")))
                .andExpect(content().string(containsString("개인정보 처리방침")))
                .andExpect(content().string(containsString("<td>홍길동</td>")))
                .andExpect(content().string(containsString("mailto:privacy@example.com")));
    }
}
