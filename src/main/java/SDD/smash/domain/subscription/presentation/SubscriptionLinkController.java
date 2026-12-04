package SDD.smash.domain.subscription.presentation;

import SDD.smash.domain.subscription.application.SubscriptionService;
import SDD.smash.domain.subscription.application.dto.LinkState;
import SDD.smash.domain.subscription.application.dto.SubscriptionLinkView;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/**
 * 메일 속 링크(구독 확정·수신 거부)를 브라우저로 열었을 때의 화면.
 *
 * <p>프론트엔드 페이지 없이 동작하도록 백엔드가 간단한 HTML 을 직접 돌려준다.
 *
 * <p><b>GET 은 아무것도 바꾸지 않는다.</b> 메일 보안 스캐너가 링크를 미리 열어도 구독이 확정되거나
 * 해지되지 않도록, GET 은 버튼 하나짜리 화면만 보여주고 실제 처리는 그 버튼의 POST 가 한다.
 * 수신 거부 POST 는 메일 클라이언트의 원클릭 수신 거부(RFC 8058)도 같은 주소로 받는다.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/subscriptions")
public class SubscriptionLinkController {

    private static final MediaType HTML = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

    private final SubscriptionService subscriptionService;

    @GetMapping("/confirm")
    public ResponseEntity<String> confirmPage(@RequestParam(name = "token", required = false) String token) {
        SubscriptionLinkView view = subscriptionService.viewConfirmation(token);
        return page(view.state(), SubscriptionPages.confirm(view, token));
    }

    @PostMapping("/confirm")
    public ResponseEntity<String> confirm(@RequestParam(name = "token", required = false) String token) {
        SubscriptionLinkView view = subscriptionService.confirm(token);
        return page(view.state(), SubscriptionPages.confirm(view, token));
    }

    @GetMapping("/unsubscribe")
    public ResponseEntity<String> unsubscribePage(@RequestParam(name = "token", required = false) String token) {
        SubscriptionLinkView view = subscriptionService.viewUnsubscribe(token);
        return page(view.state(), SubscriptionPages.unsubscribe(view, token));
    }

    @PostMapping("/unsubscribe")
    public ResponseEntity<String> unsubscribe(@RequestParam(name = "token", required = false) String token) {
        SubscriptionLinkView view = subscriptionService.unsubscribe(token);
        return page(view.state(), SubscriptionPages.unsubscribe(view, token));
    }

    private ResponseEntity<String> page(LinkState state, String html) {
        HttpStatus status = (state == LinkState.INVALID) ? HttpStatus.NOT_FOUND : HttpStatus.OK;
        return ResponseEntity.status(status)
                .contentType(HTML)
                .cacheControl(CacheControl.noStore())
                // 주소에 토큰이 있으므로 다른 사이트로 Referer 가 나가지 않게 한다.
                .header("Referrer-Policy", "same-origin")
                .header("X-Robots-Tag", "noindex, nofollow")
                .body(html);
    }
}
