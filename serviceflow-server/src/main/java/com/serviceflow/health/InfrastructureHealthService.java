package com.serviceflow.health;

import com.serviceflow.shared.web.TraceContext;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;




@Service
public class InfrastructureHealthService {

    private static final Logger log = LoggerFactory.getLogger(InfrastructureHealthService.class);
    private static final String BASELINE_PROBE_KEY = "P0_BASELINE";

    private final JdbcTemplate jdbcTemplate;
    private final RedisConnectionFactory redisConnectionFactory;
    private final Flyway flyway;

    public InfrastructureHealthService(JdbcTemplate jdbcTemplate,
                                       RedisConnectionFactory redisConnectionFactory,
                                       Flyway flyway) {
        this.jdbcTemplate = jdbcTemplate;
        this.redisConnectionFactory = redisConnectionFactory;
        this.flyway = flyway;
    }

    public HealthResponse check() {
        HealthComponent database = checkDatabase();
        HealthComponent redis = checkRedis();
        HealthStatus overall = resolveOverall(database.status(), redis.status());
        return new HealthResponse(overall, "serviceflow-server", Instant.now(),
                TraceContext.current(), Map.of("database", database, "redis", redis));
    }

    private HealthComponent checkDatabase() {
        try {
            String description = jdbcTemplate.queryForObject(
                    "SELECT description FROM sf_baseline_probe WHERE probe_key = ?",
                    String.class, BASELINE_PROBE_KEY);
            MigrationInfo current = flyway.info().current();
            String version = current == null || current.getVersion() == null
                    ? "UNKNOWN" : current.getVersion().toString();
            return new HealthComponent(HealthStatus.UP, "Flyway V" + version + ": " + description);
        } catch (RuntimeException ex) {
            log.warn("Database baseline probe failed: {}", ex.getMessage());
            return new HealthComponent(HealthStatus.DOWN, "数据库或基线迁移不可用");
        }
    }

    private HealthComponent checkRedis() {
        try (RedisConnection connection = redisConnectionFactory.getConnection()) {
            String reply = connection.ping();
            if (reply != null && "PONG".equalsIgnoreCase(reply)) {
                return new HealthComponent(HealthStatus.UP, "Redis PING 返回 PONG");
            }
            return new HealthComponent(HealthStatus.DOWN, "Redis PING 返回异常结果");
        } catch (RuntimeException ex) {
            log.warn("Redis probe failed: {}", ex.getMessage());
            return new HealthComponent(HealthStatus.DOWN, "Redis 不可连接");
        }
    }

    private static HealthStatus resolveOverall(HealthStatus database, HealthStatus redis) {
        if (database == HealthStatus.DOWN) {
            return HealthStatus.DOWN;
        }
        if (database == HealthStatus.UP && redis == HealthStatus.UP) {
            return HealthStatus.UP;
        }
        return HealthStatus.DEGRADED;
    }
}
