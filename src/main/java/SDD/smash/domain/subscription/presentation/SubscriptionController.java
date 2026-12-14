package SDD.smash.domain.subscription.presentation;

import SDD.smash.domain.subscription.application.SubscriptionService;
import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.PrivacyConsent;
import SDD.smash.domain.subscription.presentation.dto.SubscribeRequest;
import SDD.smash.domain.subscription.presentation.dto.SubscribeResponse;
import SDD.smash.global.domain.model.SigunguCode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 관심 지역 구독 신청 API. 확인 메일의 링크로 확정해야 구독이 완료된다. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
public class SubscriptionController {

    private final SubscriptionService subscriptionService;

    /**
     * 동의를 가장 먼저 확인한다 — 동의하지 않은 요청의 이메일은 형식 검사로도 다루지 않는다.
     */
    @PostMapping("/subscriptions")
    public ResponseEntity<SubscribeResponse> subscribe(@Valid @RequestBody SubscribeRequest request) {
        PrivacyConsent consent = PrivacyConsent.of(request.privacyConsent());
        subscriptionService.subscribe(EmailAddress.of(request.email()), SigunguCode.of(request.sigunguCode()),
                consent);
        return ResponseEntity.accepted().body(SubscribeResponse.ok());
    }
}
