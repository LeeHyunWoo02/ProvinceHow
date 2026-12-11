package SDD.smash.domain.support.infrastructure.cache;

import SDD.smash.domain.support.domain.model.SupportPolicyNo;
import SDD.smash.domain.support.domain.model.SupportTag;
import SDD.smash.domain.support.domain.port.SupportPolicyFirstSeenRepository;
import SDD.smash.global.domain.model.SigunguCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 지원정책 첫 수집 기록의 Redis 구현. 조합마다 키 두 개를 쓴다.
 *
 * <ul>
 *   <li>{@code support:first-seen:{sigunguCode}:{TAG_NAME}} — Sorted Set. 멤버는 정책 번호, 점수는
 *       처음 수집된 시각(epoch 밀리초)이다. 기준선 정책의 점수는 0 이라
 *       어떤 기간 조회에도 잡히지 않는다.</li>
 *   <li>{@code support:first-seen:{sigunguCode}:{TAG_NAME}:baseline} — String. 기준선을 남긴 시각
 *       (ISO-8601, UTC). 키가 있으면 기준선이 있다. 0건으로 남긴 기준선은 Sorted Set 이 생기지 않으므로
 *       기준선 여부를 이 키로 따로 표시한다.</li>
 * </ul>
 *
 * <p>정책 원본({@code support:policy:*})처럼 <b>만료를 걸지 않는다</b>. 이 기록이 사라지면 그 조합의
 * 기준선부터 다시 잡혀, 사라진 동안 새로 나온 정책을 알리지 못한다. 키 수는 시군구 × 태그 × 2 로 유한하다.
 *
 * <p>값은 {@code redis-cli} 로 읽을 수 있게 문자열로 저장한다(redis-conventions §3 규칙 6).
 */
@Component
public class SupportPolicyFirstSeenRedisAdapter implements SupportPolicyFirstSeenRepository {

    private static final String KEY_PREFIX = "support:first-seen:";
    private static final String BASELINE_SUFFIX = ":baseline";
    private static final double BASELINE_SCORE = 0;

    private final StringRedisTemplate redis;
    private final Clock clock;

    @Autowired
    public SupportPolicyFirstSeenRedisAdapter(StringRedisTemplate redis) {
        this(redis, Clock.systemUTC());
    }

    /** 기준선 시각을 고정해 검증하기 위한 생성자. */
    SupportPolicyFirstSeenRedisAdapter(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    @Override
    public boolean hasBaseline(SigunguCode code, SupportTag tag) {
        return Boolean.TRUE.equals(redis.hasKey(baselineKey(code, tag)));
    }

    /** 정책을 먼저 남기고 기준선 표시를 나중에 남긴다. 그 사이에 실패하면 다음 수집이 기준선을 다시 잡는다. */
    @Override
    public void saveBaseline(SigunguCode code, SupportTag tag, Set<SupportPolicyNo> policyNos) {
        addIfAbsent(code, tag, policyNos, BASELINE_SCORE);
        redis.opsForValue().set(baselineKey(code, tag), DateTimeFormatter.ISO_INSTANT.format(clock.instant()));
    }

    @Override
    public int saveFirstSeen(SigunguCode code, SupportTag tag, Set<SupportPolicyNo> policyNos, Instant collectedAt) {
        return addIfAbsent(code, tag, policyNos, collectedAt.toEpochMilli());
    }

    /** 점수는 밀리초라 {@code after} 와 같은 밀리초에 수집된 정책은 이미 지난 것으로 본다. */
    @Override
    public Set<SupportPolicyNo> findFirstSeenBetween(SigunguCode code, SupportTag tag, Instant after, Instant until) {
        long min = after.toEpochMilli() + 1;
        long max = until.toEpochMilli();
        if (min > max) {
            return Set.of();
        }
        Set<String> members = redis.opsForZSet().rangeByScore(firstSeenKey(code, tag), min, max);
        Set<SupportPolicyNo> result = new LinkedHashSet<>();
        if (members != null) {
            members.forEach(member -> result.add(SupportPolicyNo.of(member)));
        }
        return result;
    }

    /** {@code ZADD NX}. 이미 있는 번호의 점수(처음 수집된 시각)는 바뀌지 않는다. 새로 넣은 수를 돌려준다. */
    private int addIfAbsent(SigunguCode code, SupportTag tag, Set<SupportPolicyNo> policyNos, double score) {
        if (policyNos == null || policyNos.isEmpty()) {
            return 0;
        }
        Set<TypedTuple<String>> tuples = new LinkedHashSet<>();
        for (SupportPolicyNo policyNo : policyNos) {
            tuples.add(new DefaultTypedTuple<>(policyNo.value(), score));
        }
        Long added = redis.opsForZSet().addIfAbsent(firstSeenKey(code, tag), tuples);
        return added == null ? 0 : added.intValue();
    }

    /** {@code tag.name()} 을 쓴다(redis-conventions §4.1). */
    private String firstSeenKey(SigunguCode code, SupportTag tag) {
        return KEY_PREFIX + code.value() + ":" + tag.name();
    }

    private String baselineKey(SigunguCode code, SupportTag tag) {
        return firstSeenKey(code, tag) + BASELINE_SUFFIX;
    }
}
