package SDD.smash.domain.subscription.infrastructure.persistence;

import SDD.smash.IntegrationTestSupport;
import SDD.smash.domain.subscription.application.SubscriptionCommandService;
import SDD.smash.domain.subscription.domain.model.EmailAddress;
import SDD.smash.domain.subscription.domain.model.Subscription;
import SDD.smash.domain.subscription.domain.model.SubscriptionStatus;
import SDD.smash.domain.subscription.domain.model.TokenHash;
import SDD.smash.domain.subscription.domain.port.SubscriptionRepository;
import SDD.smash.domain.subscription.domain.service.ConfirmationMailPolicy;
import SDD.smash.global.domain.model.SigunguCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 구독 저장소가 실제 MySQL 에서 기대대로 동작하는지 확인한다. <b>Docker 데몬이 떠 있어야 한다.</b>
 */
class SubscriptionRepositoryIntegrationTest extends IntegrationTestSupport {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final Duration TTL = Duration.ofHours(24);
    private static final EmailAddress EMAIL = EmailAddress.of("user@example.com");
    private static final SigunguCode ANDONG = SigunguCode.of("47170");
    private static final SigunguCode JEONJU = SigunguCode.of("52110");
    private static final ConfirmationMailPolicy POLICY =
            new ConfirmationMailPolicy(TTL, Duration.ofMinutes(10), 3, 5);

    @Autowired
    private SubscriptionCommandService commandService;

    @Autowired
    private SubscriptionRepository repository;

    @Autowired
    @Qualifier("dataDBSource")
    private DataSource dataSource;

    @Autowired
    @Qualifier("dataTransactionManager")
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void clean() {
        jdbc().update("DELETE FROM region_subscription");
    }

    @Test
    @DisplayName("미확정 구독은 확정 목록에 나오지 않고, 확정하면 그 지역의 목록에만 나온다")
    void listsOnlyConfirmedSubscriptionsOfTheRegion() {
        commandService.prepareConfirmation(EMAIL, ANDONG, hash('a'), NOW, POLICY);
        commandService.prepareConfirmation(EmailAddress.of("other@example.com"), ANDONG, hash('b'), NOW, POLICY);
        commandService.prepareConfirmation(EMAIL, JEONJU, hash('c'), NOW, POLICY);

        assertThat(repository.findConfirmedBy(ANDONG)).isEmpty();

        commandService.confirm(hash('a'), NOW.plusSeconds(60));

        assertThat(repository.findConfirmedBy(ANDONG))
                .singleElement()
                .satisfies(subscription -> {
                    assertThat(subscription.email()).isEqualTo(EMAIL);
                    assertThat(subscription.confirmedAt()).isEqualTo(NOW.plusSeconds(60));
                });
        assertThat(repository.findConfirmedBy(JEONJU)).isEmpty();
    }

    @Test
    @DisplayName("만료된 토큰은 확정되지 않고 행은 미확정으로 남는다")
    void expiredTokenDoesNotConfirm() {
        commandService.prepareConfirmation(EMAIL, ANDONG, hash('a'), NOW, POLICY);

        Optional<Subscription> result = commandService.confirm(hash('a'), NOW.plus(TTL));

        assertThat(result).isEmpty();
        assertThat(statuses()).containsExactly("PENDING");
        assertThat(repository.findConfirmedBy(ANDONG)).isEmpty();
    }

    @Test
    @DisplayName("수신 거부하면 행이 사라지고, 없는 행을 다시 지우면 false 다")
    void deleteRemovesTheRow() {
        Subscription saved = commandService.prepareConfirmation(EMAIL, ANDONG, hash('a'), NOW, POLICY).orElseThrow();
        commandService.confirm(hash('a'), NOW);

        assertThat(commandService.delete(saved.id())).isTrue();

        assertThat(rowCount()).isZero();
        assertThat(commandService.delete(saved.id())).isFalse();
    }

    @Test
    @DisplayName("같은 (이메일, 지역)은 한 행이다 - 두 번째 저장은 아무것도 하지 않는다")
    void sameEmailAndRegionIsStoredOnce() {
        Subscription first = Subscription.request(EMAIL, ANDONG, hash('a'), NOW, TTL);
        Subscription second = Subscription.request(EMAIL, ANDONG, hash('b'), NOW, TTL);

        assertThat(inTransaction(() -> repository.saveIfAbsent(first))).isTrue();
        assertThat(inTransaction(() -> repository.saveIfAbsent(second))).isFalse();

        assertThat(rowCount()).isEqualTo(1);
        assertThat(repository.findBy(EMAIL, ANDONG).orElseThrow().confirmTokenHash()).isEqualTo(hash('a'));
        // 같은 이메일의 다른 지역은 별도 행이다.
        assertThat(inTransaction(() -> repository.saveIfAbsent(Subscription.request(EMAIL, JEONJU, hash('c'), NOW, TTL))))
                .isTrue();
        assertThat(rowCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("재발송 간격 안의 재신청은 행을 바꾸지 않고, 간격이 지나면 토큰과 발송 횟수가 갱신된다")
    void resendUpdatesTokenOnlyAfterInterval() {
        commandService.prepareConfirmation(EMAIL, ANDONG, hash('a'), NOW, POLICY);

        Optional<Subscription> tooSoon =
                commandService.prepareConfirmation(EMAIL, ANDONG, hash('b'), NOW.plusSeconds(60), POLICY);
        Optional<Subscription> afterInterval =
                commandService.prepareConfirmation(EMAIL, ANDONG, hash('c'), NOW.plusSeconds(600), POLICY);

        assertThat(tooSoon).isEmpty();
        assertThat(afterInterval).isPresent();
        Subscription stored = repository.findBy(EMAIL, ANDONG).orElseThrow();
        assertThat(stored.confirmTokenHash()).isEqualTo(hash('c'));
        assertThat(stored.confirmMailCount()).isEqualTo(2);
        assertThat(stored.lastMailSentAt()).isEqualTo(NOW.plusSeconds(600));
        assertThat(rowCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("발송 실패를 되돌리면 마지막 발송 시각이 NULL 이 된다")
    void revertClearsLastMailSentAt() {
        Subscription saved = commandService.prepareConfirmation(EMAIL, ANDONG, hash('a'), NOW, POLICY).orElseThrow();

        commandService.revertConfirmationMail(saved.id(), hash('a'));

        Subscription stored = repository.findBy(saved.id()).orElseThrow();
        assertThat(stored.lastMailSentAt()).isNull();
        assertThat(stored.confirmMailCount()).isZero();
    }

    @Test
    @DisplayName("만료된 미확정 신청만 정리한다 - 확정된 구독과 유효한 신청은 남는다")
    void deletesOnlyExpiredPending() {
        Instant old = NOW.minus(Duration.ofDays(3));
        commandService.prepareConfirmation(EmailAddress.of("expired@example.com"), ANDONG, hash('a'), old, POLICY);
        commandService.prepareConfirmation(EmailAddress.of("confirmed@example.com"), ANDONG, hash('b'), old, POLICY);
        commandService.confirm(hash('b'), old.plusSeconds(60));
        commandService.prepareConfirmation(EmailAddress.of("alive@example.com"), ANDONG, hash('c'), NOW, POLICY);

        int deleted = commandService.deleteExpiredPending(NOW);

        assertThat(deleted).isEqualTo(1);
        assertThat(jdbc().queryForList("SELECT email FROM region_subscription ORDER BY email", String.class))
                .containsExactly("alive@example.com", "confirmed@example.com");
    }

    @Test
    @DisplayName("다른 지역의 미확정 신청 수는 만료·확정된 것과 같은 지역을 빼고 센다")
    void countsOtherAlivePendingRequests() {
        commandService.prepareConfirmation(EMAIL, ANDONG, hash('a'), NOW, POLICY);
        commandService.prepareConfirmation(EMAIL, JEONJU, hash('b'), NOW, POLICY);
        commandService.prepareConfirmation(EMAIL, SigunguCode.of("11110"), hash('c'), NOW, POLICY);
        commandService.confirm(hash('c'), NOW);
        commandService.prepareConfirmation(EMAIL, SigunguCode.of("26110"), hash('d'), NOW.minus(Duration.ofDays(3)), POLICY);
        commandService.prepareConfirmation(EmailAddress.of("other@example.com"), JEONJU, hash('e'), NOW, POLICY);

        assertThat(repository.countPendingExcluding(EMAIL, ANDONG, NOW)).isEqualTo(1);
        assertThat(repository.countPendingExcluding(EMAIL, SigunguCode.of("28110"), NOW)).isEqualTo(2);
    }

    @Test
    @DisplayName("테이블에는 정해진 컬럼만 있다 - IP·User-Agent 같은 값을 저장하지 않는다")
    void tableHasOnlyTheAllowedColumns() {
        List<String> columns = jdbc().queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = DATABASE() AND table_name = 'region_subscription'
                """, String.class);

        assertThat(columns).extracting(String::toLowerCase).containsExactlyInAnyOrder(
                "id", "email", "sigungu_code", "status", "requested_at", "confirmed_at",
                "confirm_token_hash", "confirm_expires_at", "last_mail_sent_at", "confirm_mail_count",
                "notified_until");
    }

    @Test
    @DisplayName("확정된 구독 전체를 이메일 순으로 모아 준다 - 미확정은 빠진다")
    void listsAllConfirmedOrderedByEmail() {
        commandService.prepareConfirmation(EmailAddress.of("zoe@example.com"), ANDONG, hash('a'), NOW, POLICY);
        commandService.prepareConfirmation(EMAIL, JEONJU, hash('b'), NOW, POLICY);
        commandService.prepareConfirmation(EMAIL, ANDONG, hash('c'), NOW, POLICY);
        commandService.prepareConfirmation(EmailAddress.of("pending@example.com"), ANDONG, hash('d'), NOW, POLICY);
        commandService.confirm(hash('a'), NOW);
        commandService.confirm(hash('b'), NOW);
        commandService.confirm(hash('c'), NOW);

        assertThat(commandService.findAllConfirmed())
                .extracting(subscription -> subscription.email().value() + "/" + subscription.sigunguCode().value())
                .containsExactly("user@example.com/52110", "user@example.com/47170", "zoe@example.com/47170");
    }

    @Test
    @DisplayName("알림을 보내면 알림 기준 시각이 저장되고, 뒤로 가는 기록은 무시된다")
    void storesNotificationCursor() {
        commandService.prepareConfirmation(EMAIL, ANDONG, hash('a'), NOW, POLICY);
        Subscription confirmed = commandService.confirm(hash('a'), NOW).orElseThrow();
        Instant sentAt = NOW.plus(Duration.ofDays(1));

        commandService.markNotified(confirmed.id(), sentAt);
        commandService.markNotified(confirmed.id(), sentAt.minusSeconds(60));

        Subscription stored = repository.findBy(confirmed.id()).orElseThrow();
        assertThat(stored.notifiedUntil()).isEqualTo(sentAt);
        assertThat(stored.newPoliciesSince()).isEqualTo(sentAt);
    }

    @Test
    @DisplayName("알림 직전에 수신 거부된 구독은 알림 기록 때문에 되살아나지 않는다")
    void markNotifiedDoesNotResurrectDeletedSubscription() {
        commandService.prepareConfirmation(EMAIL, ANDONG, hash('a'), NOW, POLICY);
        Subscription confirmed = commandService.confirm(hash('a'), NOW).orElseThrow();
        commandService.delete(confirmed.id());

        commandService.markNotified(confirmed.id(), NOW.plusSeconds(60));

        assertThat(rowCount()).isZero();
    }

    @Test
    @DisplayName("상태는 문자열로 저장된다")
    void storesStatusAsString() {
        commandService.prepareConfirmation(EMAIL, ANDONG, hash('a'), NOW, POLICY);
        commandService.confirm(hash('a'), NOW);

        assertThat(statuses()).containsExactly(SubscriptionStatus.CONFIRMED.name());
    }

    private static TokenHash hash(char fill) {
        return TokenHash.of(String.valueOf(fill).repeat(64));
    }

    private boolean inTransaction(java.util.function.BooleanSupplier action) {
        return Boolean.TRUE.equals(new TransactionTemplate(transactionManager).execute(status -> action.getAsBoolean()));
    }

    private List<String> statuses() {
        return jdbc().queryForList("SELECT status FROM region_subscription", String.class);
    }

    private int rowCount() {
        return jdbc().queryForObject("SELECT COUNT(*) FROM region_subscription", Integer.class);
    }

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }
}
