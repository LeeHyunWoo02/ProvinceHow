package SDD.smash.domain.subscription.presentation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 관심 지역 알림 구독의 개인정보 처리방침 화면.
 *
 * <p>구독 화면(프론트)의 동의 문구, 구독 확정 화면, 모든 구독 메일이 이 주소를 가리킨다.
 * 내용은 바뀌지 않으므로 기동 시 한 번 만들어 두고 캐시를 허용한다.
 */
@RestController
@RequestMapping("/api/subscriptions")
public class PrivacyPolicyController {

    private static final MediaType HTML = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

    private final String html;

    public PrivacyPolicyController(
            @Value("${subscription.privacy.officer-name:}") String officerName,
            @Value("${subscription.privacy.contact-email:}") String contactEmail) {
        this.html = PrivacyPolicyPage.render(officerName, contactEmail);
    }

    @GetMapping("/privacy")
    public ResponseEntity<String> privacyPolicy() {
        return ResponseEntity.ok()
                .contentType(HTML)
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
                .body(html);
    }
}
