package de.tum.cit.aet.artemis.plagiarism.config;

import static de.tum.cit.aet.artemis.core.config.Constants.REDIS;

import java.nio.file.Path;
import java.time.Duration;

import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;

import de.tum.cit.aet.artemis.core.config.DistributedDataProviderResolver;
import de.tum.cit.aet.jplag.EmbeddedJplag;
import de.tum.cit.aet.jplag.JplagClient;
import de.tum.cit.aet.jplag.JplagQueue;

/**
 * Selects where JPlag runs. The engine and its parsers are not on the server's classpath.
 * <p>
 * With the Redis distributed data provider, jobs go to JPlag workers through the same Redis or Valkey store. The transport is shared with a worker that is not a
 * Spring application, so it uses the Redisson client directly with its own keys and codecs instead of the provider's structures. With the Local provider there is no
 * other process to hand a job to, and the server starts the installed engine as a child JVM.
 */
@Lazy
@Configuration(proxyBeanMethods = false)
@Conditional(PlagiarismEnabled.class)
public class JPlagConfiguration {

    private static final Logger log = LoggerFactory.getLogger(JPlagConfiguration.class);

    private static final String EMBEDDED = "embedded";

    private static final String REMOTE = "remote";

    @Bean(destroyMethod = "close")
    JplagClient jplagClient(Environment environment, ObjectProvider<RedissonClient> redisson, @Value("${artemis.jplag.mode:}") String configuredMode,
            @Value("${artemis.jplag.engine-path:artemis-jplag}") String enginePath, @Value("${artemis.jplag.engine-max-heap:2g}") String engineMaxHeap,
            @Value("${artemis.jplag.timeout:3600s}") Duration timeout, @Value("${artemis.jplag.max-in-flight:2}") int maxInFlight) {
        boolean redis = DistributedDataProviderResolver.isProvider(environment, REDIS);
        String mode = configuredMode.isBlank() ? (redis ? REMOTE : EMBEDDED) : configuredMode.strip();
        if (EMBEDDED.equalsIgnoreCase(mode)) {
            log.info("JPlag runs as a child process of this node with the engine in {}", Path.of(enginePath).toAbsolutePath());
            var embedded = new EmbeddedJplag(Path.of(enginePath), engineMaxHeap, timeout);
            embedded.problem().ifPresent(problem -> log.warn("{} Plagiarism checks fail with HTTP 503 until then.", problem));
            return embedded;
        }
        if (REMOTE.equalsIgnoreCase(mode) && redis) {
            log.info("JPlag jobs are sent to JPlag workers through the distributed data store");
            return new JplagQueue(redisson.getObject(), timeout, maxInFlight);
        }
        throw new IllegalStateException("artemis.jplag.mode must be 'embedded', or 'remote' together with the Redis distributed data provider, but is '" + mode + "'");
    }

    /**
     * Shows on the admin health page whether a JPlag worker is alive.
     *
     * @param client the JPlag client of this node
     * @return the health indicator, named {@code jplagWorker} on the page
     */
    @Bean
    JPlagWorkerHealthIndicator jplagWorkerHealthIndicator(JplagClient client) {
        return new JPlagWorkerHealthIndicator(client);
    }
}
