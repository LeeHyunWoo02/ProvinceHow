package SDD.smash.domain.support.application;

import SDD.smash.domain.address.application.AddressQueryService;
import SDD.smash.global.domain.model.SigunguCode;
import SDD.smash.domain.support.application.dto.NewSupportPolicyView;
import SDD.smash.domain.support.application.dto.SupportPolicyView;
import SDD.smash.domain.support.application.dto.SupportTagView;
import SDD.smash.domain.support.domain.model.SupportPolicy;
import SDD.smash.domain.support.domain.model.SupportPolicyNo;
import SDD.smash.domain.support.domain.model.SupportTag;
import SDD.smash.domain.support.domain.port.SupportPolicyFirstSeenRepository;
import SDD.smash.domain.support.domain.port.SupportPolicyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 지원정책 조회 유스케이스. {@code recommendation} 과 {@code subscription} 이 support 를 호출하는 통로다.
 *
 * <p>RDB 가 없는 컨텍스트라 {@code @Transactional} 이 없다. 정본은 Redis 이며
 * {@code SupportPolicyRepository} 포트 뒤에 있다(redis-conventions §2.2).
 */
@Service
@RequiredArgsConstructor
public class SupportQueryService {

    private final AddressQueryService addressQueryService;
    private final SupportPolicyRepository supportPolicyRepository;
    private final SupportPolicyFirstSeenRepository supportPolicyFirstSeenRepository;

    /**
     * As-Is 는 "어느 태그에도 데이터가 없으면 null"을 구분했다. 정본 저장소 포트의
     * {@code countBy} 가 {@code int} 를 돌려주므로 그 구분은 더는 표현할 수 없어
     * 합계를 그대로 돌려준다(데이터가 전혀 없으면 0). 이 메서드가 아직 호출되지 않으므로
     * 지금은 관측 가능한 차이가 없다.
     */
    public Integer getAllSupportCount(SigunguCode sigunguCode) {
        addressQueryService.checkSigunguExistsOrThrow(sigunguCode);

        int total = 0;
        for (SupportTag tag : SupportTag.values()) {
            total += supportPolicyRepository.countBy(sigunguCode, tag);
        }
        return total;
    }

    /** As-Is 순서 그대로 — {@code supportChoice} 판정이 시군구 검증보다 먼저다. */
    public Integer getFitSupportCount(SigunguCode sigunguCode, Integer supportChoice) {
        if (supportChoice == null || supportChoice == 0) {
            return null;
        }
        addressQueryService.checkSigunguExistsOrThrow(sigunguCode);

        int sum = 0;
        for (SupportTag tag : SupportTag.fromChoiceMask(supportChoice)) {
            sum += supportPolicyRepository.countBy(sigunguCode, tag);
        }
        return sum;
    }

    /**
     * 지원정책 태그 카탈로그. 다른 컨텍스트(recommendation)가 도메인 enum {@code SupportTag} 를
     * 직접 참조하지 않도록 support 의 공개 진입점에서 노출한다.
     */
    public List<SupportTagView> getAllTags() {
        List<SupportTagView> result = new ArrayList<>();
        for (SupportTag tag : SupportTag.values()) {
            result.add(new SupportTagView(tag.name(), tag.getValue()));
        }
        return result;
    }

    /**
     * 이 시군구에서 {@code after} 초과 {@code until} 이하에 <b>처음 수집된</b> 정책. 구독 알림이 쓴다.
     *
     * <p>여러 태그에 같이 실린 정책은 한 번만 담는다. 기준선(첫 수집 기록을 시작하기 전부터 있던 정책)은
     * 담기지 않는다. 기록은 남았지만 지금 정책 목록에서 빠진 정책은 내용을 알 수 없어 담지 않는다.
     *
     * <p>시군구 존재 여부를 확인하지 않는다. 호출자가 이미 검증된 코드로 부른다(구독 신청 때 검증한다).
     */
    public List<NewSupportPolicyView> getNewPolicies(SigunguCode sigunguCode, Instant after, Instant until) {
        Set<SupportPolicyNo> newPolicyNos = new HashSet<>();
        for (SupportTag tag : SupportTag.values()) {
            newPolicyNos.addAll(supportPolicyFirstSeenRepository.findFirstSeenBetween(sigunguCode, tag, after, until));
        }
        if (newPolicyNos.isEmpty()) {
            return List.of();
        }

        Map<SupportPolicyNo, NewSupportPolicyView> found = new LinkedHashMap<>();
        for (SupportTag tag : SupportTag.values()) {
            for (SupportPolicy policy : supportPolicyRepository.findBy(sigunguCode, tag)) {
                if (policy.policyNo() != null && newPolicyNos.contains(policy.policyNo())) {
                    found.putIfAbsent(policy.policyNo(), NewSupportPolicyView.from(policy));
                }
            }
        }
        return List.copyOf(found.values());
    }

    /**
     * As-Is 는 어느 태그에도 데이터가 없으면 {@code null} 을 돌려줬다. {@code findBy} 가
     * 빈 목록을 돌려주는 정본 저장소 포트라 여기서는 빈 목록으로 대신한다.
     */
    public List<SupportPolicyView> getAllSupportPolicies(SigunguCode sigunguCode) {
        addressQueryService.checkSigunguExistsOrThrow(sigunguCode);

        List<SupportPolicyView> result = new ArrayList<>();
        for (SupportTag tag : SupportTag.values()) {
            for (var policy : supportPolicyRepository.findBy(sigunguCode, tag)) {
                result.add(SupportPolicyView.from(policy));
            }
        }
        return result;
    }
}
