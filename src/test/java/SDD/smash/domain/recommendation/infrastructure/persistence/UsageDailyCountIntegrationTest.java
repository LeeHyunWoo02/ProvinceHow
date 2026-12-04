package SDD.smash.domain.recommendation.infrastructure.persistence;

import SDD.smash.IntegrationTestSupport;
import SDD.smash.domain.recommendation.application.UsageDailyCountService;
import SDD.smash.global.domain.model.SigunguCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 일별 사용 건수 upsert 가 실제 MySQL 에서 "있으면 +1, 없으면 생성"으로 동작하는지 확인한다.
 * <b>Docker 데몬이 떠 있어야 한다.</b>
 */
class UsageDailyCountIntegrationTest extends IntegrationTestSupport {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 4);

    @Autowired
    private UsageDailyCountService usageDailyCountService;

    @Autowired
    @Qualifier("dataDBSource")
    private DataSource dataSource;

    @BeforeEach
    void clean() {
        jdbcTemplate().update("DELETE FROM usage_daily_count WHERE usage_date = ?", DATE);
    }

    @Test
    @DisplayName("같은 날짜·시군구의 상세 조회 두 번은 1행에 건수 2로 쌓인다")
    void accumulatesSameKeyIntoSingleRow() {
        SigunguCode andong = SigunguCode.of("47170");

        usageDailyCountService.incrementDetailView(DATE, andong);
        usageDailyCountService.incrementDetailView(DATE, andong);

        assertThat(counts("DETAIL_VIEW", "47170")).containsExactly(2L);
    }

    @Test
    @DisplayName("시군구가 다르면 서로 다른 행으로 쌓인다")
    void separatesRowsBySigungu() {
        usageDailyCountService.incrementDetailView(DATE, SigunguCode.of("47170"));
        usageDailyCountService.incrementDetailView(DATE, SigunguCode.of("52110"));

        assertThat(counts("DETAIL_VIEW", "47170")).containsExactly(1L);
        assertThat(counts("DETAIL_VIEW", "52110")).containsExactly(1L);
    }

    @Test
    @DisplayName("지역이 없는 추천 실행도 두 번이면 1행에 건수 2로 쌓인다")
    void accumulatesRecommendRunsIntoSingleRow() {
        usageDailyCountService.incrementRecommendRun(DATE);
        usageDailyCountService.incrementRecommendRun(DATE);

        assertThat(counts("RECOMMEND_RUN", "NONE")).containsExactly(2L);
    }

    private List<Long> counts(String eventType, String sigunguCode) {
        return jdbcTemplate().queryForList(
                "SELECT event_count FROM usage_daily_count WHERE usage_date = ? AND event_type = ? AND sigungu_code = ?",
                Long.class, DATE, eventType, sigunguCode);
    }

    private JdbcTemplate jdbcTemplate() {
        return new JdbcTemplate(dataSource);
    }
}
