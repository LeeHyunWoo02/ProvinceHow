package SDD.smash.domain.support.infrastructure.cache;

import SDD.smash.RedisTestContainer;
import SDD.smash.domain.support.domain.model.SupportPolicyNo;
import SDD.smash.domain.support.domain.model.SupportTag;
import SDD.smash.global.domain.model.SigunguCode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 첫 수집 기록 어댑터. {@code ZADD NX} 와 점수 범위 조회가 의도대로 도는지 <b>실제 Redis 7</b>
 * (Testcontainers)로 확인한다. Docker 데몬이 떠 있어야 한다.
 */
class SupportPolicyFirstSeenRedisAdapterTest {

    private static final SigunguCode JONGNO = SigunguCode.of("11110");
    private static final SupportTag TAG = SupportTag.HOUSING_SUPPORT;
    private static final Instant BASELINE_AT = Instant.parse("2026-12-11T00:00:00Z");
    private static final Instant DAY_1 = Instant.parse("2026-12-12T00:00:00Z");
    private static final Instant DAY_2 = Instant.parse("2026-12-13T00:00:00Z");
    private static final Instant DAY_3 = Instant.parse("2026-12-14T00:00:00Z");

    private static final SupportPolicyNo OLD = SupportPolicyNo.of("P-OLD");
    private static final SupportPolicyNo FIRST = SupportPolicyNo.of("P-1");
    private static final SupportPolicyNo SECOND = SupportPolicyNo.of("P-2");

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redis;

    private SupportPolicyFirstSeenRedisAdapter adapter;

    @BeforeAll
    static void connect() {
        connectionFactory = RedisTestContainer.newConnectionFactory();
        redis = new StringRedisTemplate(connectionFactory);
    }

    @AfterAll
    static void disconnect() {
        connectionFactory.destroy();
    }

    @BeforeEach
    void setUp() {
        RedisTestContainer.flush(redis);
        adapter = new SupportPolicyFirstSeenRedisAdapter(redis, Clock.fixed(BASELINE_AT, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("기준선 정책은 어떤 기간 조회에도 잡히지 않는다")
    void baselinePoliciesAreNeverNew() {
        // when
        adapter.saveBaseline(JONGNO, TAG, Set.of(OLD));

        // then
        assertThat(adapter.hasBaseline(JONGNO, TAG)).isTrue();
        assertThat(adapter.findFirstSeenBetween(JONGNO, TAG, Instant.EPOCH, DAY_3)).isEmpty();
        assertThat(redis.opsForValue().get("support:first-seen:11110:HOUSING_SUPPORT:baseline"))
                .isEqualTo("2026-12-11T00:00:00Z");
    }

    @Test
    @DisplayName("0건으로 남긴 기준선도 기준선이다")
    void emptyBaselineIsStillABaseline() {
        // when
        adapter.saveBaseline(JONGNO, TAG, Set.of());

        // then
        assertThat(adapter.hasBaseline(JONGNO, TAG)).isTrue();
        assertThat(adapter.hasBaseline(JONGNO, SupportTag.LOAN)).isFalse();
    }

    @Test
    @DisplayName("처음 보는 번호만 기록하고, 이미 기록된 번호의 시각은 바꾸지 않는다")
    void recordsOnlyUnseenPolicyNos() {
        // given
        adapter.saveBaseline(JONGNO, TAG, Set.of(OLD));

        // when — 하루 뒤 FIRST 가 처음 나오고, 이틀 뒤에는 OLD·FIRST·SECOND 가 함께 나온다
        int day1 = adapter.saveFirstSeen(JONGNO, TAG, Set.of(OLD, FIRST), DAY_1);
        int day2 = adapter.saveFirstSeen(JONGNO, TAG, Set.of(OLD, FIRST, SECOND), DAY_2);

        // then
        assertThat(day1).isEqualTo(1);
        assertThat(day2).isEqualTo(1);
        assertThat(redis.opsForZSet().score("support:first-seen:11110:HOUSING_SUPPORT", FIRST.value()))
                .isEqualTo((double) DAY_1.toEpochMilli());
        assertThat(redis.opsForZSet().score("support:first-seen:11110:HOUSING_SUPPORT", OLD.value()))
                .isEqualTo(0.0);
    }

    @Test
    @DisplayName("기간 조회는 시작 시각을 빼고 끝 시각을 넣는다")
    void findsWithinHalfOpenInterval() {
        // given
        adapter.saveBaseline(JONGNO, TAG, Set.of(OLD));
        adapter.saveFirstSeen(JONGNO, TAG, Set.of(FIRST), DAY_1);
        adapter.saveFirstSeen(JONGNO, TAG, Set.of(SECOND), DAY_2);

        // then
        assertThat(adapter.findFirstSeenBetween(JONGNO, TAG, BASELINE_AT, DAY_3)).containsExactlyInAnyOrder(FIRST, SECOND);
        assertThat(adapter.findFirstSeenBetween(JONGNO, TAG, DAY_1, DAY_3)).containsExactly(SECOND);
        assertThat(adapter.findFirstSeenBetween(JONGNO, TAG, BASELINE_AT, DAY_1)).containsExactly(FIRST);
        assertThat(adapter.findFirstSeenBetween(JONGNO, TAG, DAY_2, DAY_3)).isEmpty();
        assertThat(adapter.findFirstSeenBetween(JONGNO, TAG, DAY_3, DAY_1)).isEmpty();
    }

    @Test
    @DisplayName("기록이 없는 조합은 빈 결과다")
    void returnsEmptyWhenNothingRecorded() {
        assertThat(adapter.hasBaseline(JONGNO, TAG)).isFalse();
        assertThat(adapter.findFirstSeenBetween(JONGNO, TAG, Instant.EPOCH, DAY_3)).isEmpty();
        assertThat(adapter.saveFirstSeen(JONGNO, TAG, Set.of(), DAY_1)).isZero();
    }

    @Test
    @DisplayName("만료를 걸지 않는다")
    void storesWithoutExpiration() {
        // when
        adapter.saveBaseline(JONGNO, TAG, Set.of(OLD));
        adapter.saveFirstSeen(JONGNO, TAG, Set.of(FIRST), DAY_1);

        // then — TTL -1 은 만료 없음
        assertThat(redis.getExpire("support:first-seen:11110:HOUSING_SUPPORT")).isEqualTo(-1L);
        assertThat(redis.getExpire("support:first-seen:11110:HOUSING_SUPPORT:baseline")).isEqualTo(-1L);
    }
}
