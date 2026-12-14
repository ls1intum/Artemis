package de.tum.cit.aet.artemis.core.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_AIWORKER;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_BUILDAGENT;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;

import de.tum.cit.aet.artemis.config.DisableRedisAutoConfig;
import de.tum.cit.aet.artemis.core.service.distributed.redisson.RedisClientListResolver;
import de.tum.cit.aet.artemis.core.service.distributed.redisson.RedisClientNameCustomizer;
import de.tum.cit.aet.artemis.core.service.distributed.redisson.RedissonDistributedDataProviderService;

/** Configures the shared Redis client, serialization and membership for standalone workers. */
@Configuration(proxyBeanMethods = false)
@Lazy
@Profile({ PROFILE_AIWORKER + " & !" + PROFILE_CORE, PROFILE_BUILDAGENT + " & !" + PROFILE_CORE })
@Import({ DisableRedisAutoConfig.class, RedissonCodecConfiguration.class, RedisClientListResolver.class, RedisClientNameCustomizer.class,
        RedissonDistributedDataProviderService.class })
public class WorkerDistributedDataConfiguration {
}
