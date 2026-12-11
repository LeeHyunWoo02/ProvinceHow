package SDD.smash.domain.support.application;

import SDD.smash.domain.address.application.AddressQueryService;
import SDD.smash.domain.support.application.dto.NewSupportPolicyView;
import SDD.smash.domain.support.domain.model.SupportPolicy;
import SDD.smash.domain.support.domain.model.SupportPolicyNo;
import SDD.smash.domain.support.domain.model.SupportTag;
import SDD.smash.domain.support.domain.port.SupportPolicyFirstSeenRepository;
import SDD.smash.domain.support.domain.port.SupportPolicyRepository;
import SDD.smash.global.domain.model.SigunguCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

/** 새 정책 조회. 첫 수집 기록에서 번호를 찾고 정책 원본에서 내용을 채우는지 본다. */
@ExtendWith(MockitoExtension.class)
class SupportQueryServiceTest {

    private static final SigunguCode ANDONG = SigunguCode.of("47170");
    private static final Instant AFTER = Instant.parse("2026-12-10T00:00:00Z");
    private static final Instant UNTIL = Instant.parse("2026-12-11T00:00:00Z");

    private static final SupportPolicy NEW_HOUSING =
            new SupportPolicy(SupportPolicyNo.of("P-1"), "청년 월세 지원", "https://example.test/1", "주거지원");
    private static final SupportPolicy OLD_HOUSING =
            new SupportPolicy(SupportPolicyNo.of("P-0"), "오래된 정책", "https://example.test/0", "주거지원");
    private static final SupportPolicy UNNUMBERED = new SupportPolicy(null, "번호 없는 정책", "", "주거지원");

    @Mock
    private AddressQueryService addressQueryService;
    @Mock
    private SupportPolicyRepository supportPolicyRepository;
    @Mock
    private SupportPolicyFirstSeenRepository supportPolicyFirstSeenRepository;

    @InjectMocks
    private SupportQueryService service;

    @Test
    @DisplayName("기간 안에 처음 수집된 정책만, 여러 태그에 실려도 한 번만 돌려준다")
    void returnsNewPoliciesOnceAcrossTags() {
        // given — P-1 이 주거·대출 두 태그에서 새로 기록됐다
        given(supportPolicyFirstSeenRepository.findFirstSeenBetween(eq(ANDONG), any(), eq(AFTER), eq(UNTIL)))
                .willReturn(Set.of());
        given(supportPolicyFirstSeenRepository.findFirstSeenBetween(ANDONG, SupportTag.HOUSING_SUPPORT, AFTER, UNTIL))
                .willReturn(Set.of(NEW_HOUSING.policyNo()));
        given(supportPolicyFirstSeenRepository.findFirstSeenBetween(ANDONG, SupportTag.LOAN, AFTER, UNTIL))
                .willReturn(Set.of(NEW_HOUSING.policyNo()));
        given(supportPolicyRepository.findBy(eq(ANDONG), any())).willReturn(List.of());
        given(supportPolicyRepository.findBy(ANDONG, SupportTag.HOUSING_SUPPORT))
                .willReturn(List.of(OLD_HOUSING, NEW_HOUSING, UNNUMBERED));
        given(supportPolicyRepository.findBy(ANDONG, SupportTag.LOAN)).willReturn(List.of(NEW_HOUSING));

        // when
        List<NewSupportPolicyView> result = service.getNewPolicies(ANDONG, AFTER, UNTIL);

        // then
        assertThat(result).containsExactly(
                new NewSupportPolicyView("P-1", "청년 월세 지원", "https://example.test/1"));
        then(addressQueryService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("기간 안에 처음 수집된 정책이 없으면 정책 원본을 읽지 않는다")
    void skipsPolicyLookupWhenNothingNew() {
        // given
        given(supportPolicyFirstSeenRepository.findFirstSeenBetween(eq(ANDONG), any(), eq(AFTER), eq(UNTIL)))
                .willReturn(Set.of());

        // when / then
        assertThat(service.getNewPolicies(ANDONG, AFTER, UNTIL)).isEmpty();
        then(supportPolicyRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("기록은 있지만 지금 정책 목록에서 빠진 정책은 내용을 알 수 없어 담지 않는다")
    void dropsRecordedPolicyMissingFromCurrentList() {
        // given
        given(supportPolicyFirstSeenRepository.findFirstSeenBetween(eq(ANDONG), any(), eq(AFTER), eq(UNTIL)))
                .willReturn(Set.of(SupportPolicyNo.of("P-GONE")));
        given(supportPolicyRepository.findBy(eq(ANDONG), any())).willReturn(List.of(OLD_HOUSING));

        // when / then
        assertThat(service.getNewPolicies(ANDONG, AFTER, UNTIL)).isEmpty();
    }
}
