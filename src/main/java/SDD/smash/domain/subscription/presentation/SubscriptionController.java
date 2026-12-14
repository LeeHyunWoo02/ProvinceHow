package SDD.smash.domain.subscription.presentation;

import SDD.smash.domain.subscription.application.SubscriptionService;
import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.PrivacyConsent;
import SDD.smash.domain.subscription.domain.model.SubscriptionRegions;
import SDD.smash.domain.subscription.presentation.dto.SubscribeRequest;
import SDD.smash.domain.subscription.presentation.dto.SubscribeResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 관심 지역 구독 신청 API. 확인 메일의 링크로 확정해야 구독이 완료된다. 한 번에 여러 지역을 신청할 수 있다. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
public class SubscriptionController {

    private final SubscriptionService subscriptionService;

    /**
     * 검사 순서: 동의 → 이메일 형식 → 지역 수 → (유스케이스) 지역 존재 → 메일 발송 가능 여부.
     * 동의를 가장 먼저 확인한다 — 동의하지 않은 요청의 이메일은 형식 검사로도 다루지 않는다.
     */
    @PostMapping("/subscriptions")
    public ResponseEntity<SubscribeResponse> subscribe(@Valid @RequestBody SubscribeRequest request) {
        PrivacyConsent consent = PrivacyConsent.of(request.privacyConsent());
        EmailAddress email = EmailAddress.of(request.email());
        SubscriptionRegions regions = SubscriptionRegions.fromRaw(request.regionCodes());
        subscriptionService.subscribe(email, regions, consent);
        return ResponseEntity.accepted().body(SubscribeResponse.ok());
    }
}
