package SDD.smash;

import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;

/**
 * 실제 Redis 가 필요한 테스트(Lua 스크립트 검증)용 컨테이너. 운영과 같은 Redis 7 이다.
 * <b>Docker 데몬이 떠 있어야 한다.</b>
 *
 * <p>{@link IntegrationTestSupport} 의 MySQL 처럼 한 번 띄워 JVM 종료까지 재사용한다.
 * 공통 베이스에 넣지 않은 것은, 다른 통합 테스트는 Redis 없이(캐시 미스로) 도는 것을 전제로 하기 때문이다.
 */
public final class RedisTestContainer {

    private static final int PORT = 6379;

    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(PORT);

    static {
        REDIS.start();
    }

    private RedisTestContainer() {
    }

    public static String host() {
        return REDIS.getHost();
    }

    public static int port() {
        return REDIS.getMappedPort(PORT);
    }

    /** 스프링 컨텍스트 없이 쓰는 템플릿. 호출자가 {@link LettuceConnectionFactory#destroy()} 로 닫는다. */
    public static LettuceConnectionFactory newConnectionFactory() {
        LettuceConnectionFactory factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration(host(), port()));
        factory.afterPropertiesSet();
        return factory;
    }

    /** 테스트 사이에 남은 키를 지운다. 이 컨테이너는 테스트 전용이라 전체를 비워도 된다. */
    public static void flush(StringRedisTemplate redis) {
        redis.execute((RedisCallback<Void>) connection -> {
            connection.serverCommands().flushDb();
            return null;
        });
    }
}
