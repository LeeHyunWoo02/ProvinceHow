package SDD.smash.domain.support.domain.port;

import SDD.smash.domain.support.domain.model.SupportPolicyNo;
import SDD.smash.domain.support.domain.model.SupportTag;
import SDD.smash.global.domain.model.SigunguCode;

import java.time.Instant;
import java.util.Set;

/**
 * 지원정책이 그 (시군구, 태그)에서 <b>처음 수집된 시각</b>의 기록. "새 정책인가"를 판단하는 근거다.
 *
 * <h2>기준선</h2>
 * 기록을 시작하기 전부터 있던 정책은 새 정책이 아니다. 그래서 조합마다 처음 기록할 때는 그때 있던 정책을
 * 기준선({@link #saveBaseline})으로 남기고, 그 뒤로는 처음 보는 번호만 수집 시각과 함께 남긴다
 * ({@link #saveFirstSeen}). 기준선 없이 기록하면 이 기록을 시작한 날 모든 정책이 새 정책이 된다.
 * 기준선 정책은 어떤 기간 조회({@link #findFirstSeenBetween})에도 잡히지 않는다.
 *
 * <p>한 번 기록된 정책은 목록에서 빠졌다가 다시 나타나도 새 정책이 아니다. 기록은 지우지 않는다.
 */
public interface SupportPolicyFirstSeenRepository {

    /** 이 조합의 기준선을 이미 남겼는가. 0건으로 남긴 기준선도 기준선이다. */
    boolean hasBaseline(SigunguCode code, SupportTag tag);

    /** 지금 있는 정책을 "기록 이전부터 있던 정책"으로 남기고, 이 조합에 기준선이 생겼음을 기록한다. */
    void saveBaseline(SigunguCode code, SupportTag tag, Set<SupportPolicyNo> policyNos);

    /**
     * 처음 보는 번호만 {@code collectedAt} 으로 남긴다. 이미 남은 번호의 시각은 바꾸지 않는다.
     *
     * @return 이번에 새로 남긴 번호 수
     */
    int saveFirstSeen(SigunguCode code, SupportTag tag, Set<SupportPolicyNo> policyNos, Instant collectedAt);

    /** {@code after} 초과 {@code until} 이하에 처음 수집된 정책의 번호. */
    Set<SupportPolicyNo> findFirstSeenBetween(SigunguCode code, SupportTag tag, Instant after, Instant until);
}
