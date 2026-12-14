package de.tum.cit.aet.artemis.core.service.connectors;

import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;

import de.tum.cit.aet.artemis.core.config.RedisDistributedDataCondition;
import de.tum.cit.aet.artemis.core.dto.health.HealthMetricDTO;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.redisson.RedisClientListResolver;

/**
 * Health indicator for the configured Redis data provider.
 */
@Lazy
@Conditional(RedisDistributedDataCondition.class)
@Component
public class RedisHealthIndicator implements HealthIndicator {

    private final RedisConnectionFactory redisConnectionFactory;

    private final RedisClientListResolver redisClientListResolver;

    @Value("${spring.data.redis.host:localhost}")
    private String redisHost;

    @Value("${spring.data.redis.port:6379}")
    private int redisPort;

    private final DistributedDataProvider provider;

    public RedisHealthIndicator(RedisConnectionFactory redisConnectionFactory, RedisClientListResolver redisClientListResolver, DistributedDataProvider provider) {
        this.redisConnectionFactory = redisConnectionFactory;
        this.redisClientListResolver = redisClientListResolver;
        this.provider = provider;
    }

    @Override
    public Health health() {
        String address = "redis://" + redisHost + ":" + redisPort;
        try (RedisConnection connection = redisConnectionFactory.getConnection()) {

            String ping = connection.ping();
            if (ping == null) {
                return identified(Health.down(), address).withDetail("ping", "Redis ping failed").build();
            }

            Set<String> uniqueClients = redisClientListResolver.getUniqueClients();
            Health.Builder health = identified(Health.up(), address);
            serverVersion(connection).ifPresent(version -> health.withDetail(HealthDetails.VERSION, version));
            return health.withDetail(HealthDetails.METRICS, List.of(HealthMetricDTO.count("connectedNodes", uniqueClients.size()))).withDetail("Ping", "Redis is up")
                    .withDetail("Unique Artemis clients", uniqueClients.size()).withDetail("Artemis Clients", uniqueClients)
                    .withDetail("This node client name", provider.getLocalMemberAddress()).build();

        }
        catch (Exception e) {
            return identified(Health.down(e), address).build();
        }
    }

    private static Health.Builder identified(Health.Builder health, String address) {
        return health.withDetail(HealthDetails.PRODUCT, "Redis").withDetail(HealthDetails.URL, address);
    }

    /** The version is nice to have, so a server that does not answer the INFO command still has a healthy ping. */
    private static Optional<String> serverVersion(RedisConnection connection) {
        try {
            Properties info = connection.serverCommands().info("server");
            return HealthDetails.sanitizeVersion(info == null ? null : info.getProperty("redis_version"));
        }
        catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
