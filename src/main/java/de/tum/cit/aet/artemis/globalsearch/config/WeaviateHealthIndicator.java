package de.tum.cit.aet.artemis.globalsearch.config;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;
import io.weaviate.client6.v1.api.WeaviateClient;

/**
 * Health indicator for the Weaviate vector database used by the global search feature.
 * Only registered when Weaviate is configured to be active (see {@link WeaviateEnabled}).
 */
@Lazy
@Conditional(WeaviateEnabled.class)
@ConditionalOnProperty(name = "artemis.openapi-docs-generation", havingValue = "false", matchIfMissing = true)
@Component
public class WeaviateHealthIndicator implements HealthIndicator {

    private static final Logger log = LoggerFactory.getLogger(WeaviateHealthIndicator.class);

    private static final String PRODUCT_NAME = "Weaviate";

    /**
     * How long the version may take at most. It stays well below the deadline of the health page, so a slow answer only hides the version and a ready instance is still
     * reported as UP.
     */
    static final Duration METADATA_TIMEOUT = Duration.ofSeconds(2);

    /**
     * The time that the readiness check and the version may take together. The health page gives up on an indicator after ten seconds, so this leaves a margin to it.
     */
    static final Duration HEALTH_BUDGET = Duration.ofSeconds(8);

    private static final Executor METADATA_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private final WeaviateClient client;

    private final WeaviateConfigurationProperties properties;

    private final Duration metadataTimeout;

    private final Duration healthBudget;

    /**
     * The lookup of the version that is running, or ran last. The client cannot abort a request that is under way, so a lookup that was given up on keeps running until the
     * client times out. Only one lookup is started at a time, so repeated health requests cannot pile up requests to a slow instance.
     */
    private CompletableFuture<Optional<String>> metadataLookup;

    @Autowired // the other constructor is only there for the tests, so Spring must be told which one to use
    public WeaviateHealthIndicator(WeaviateClient client, WeaviateConfigurationProperties properties) {
        this(client, properties, METADATA_TIMEOUT, HEALTH_BUDGET);
    }

    WeaviateHealthIndicator(WeaviateClient client, WeaviateConfigurationProperties properties, Duration metadataTimeout, Duration healthBudget) {
        this.client = client;
        this.properties = properties;
        this.metadataTimeout = metadataTimeout;
        this.healthBudget = healthBudget;
    }

    @Override
    public Health health() {
        String address = properties.scheme() + "://" + properties.httpHost() + ":" + properties.httpPort();
        long start = System.nanoTime();
        try {
            if (client.isReady()) {
                Health.Builder up = Health.up().withDetail(HealthDetails.PRODUCT, PRODUCT_NAME).withDetail(HealthDetails.URL, address);
                Duration remaining = healthBudget.minusNanos(System.nanoTime() - start);
                version(remaining.compareTo(metadataTimeout) < 0 ? remaining : metadataTimeout).ifPresent(version -> up.withDetail(HealthDetails.VERSION, version));
                return up.build();
            }
            return Health.status(ConnectorHealth.DEGRADED).withDetail(HealthDetails.PRODUCT, PRODUCT_NAME).withDetail(HealthDetails.URL, address).withDetail("ready", false)
                    .build();
        }
        catch (Exception e) {
            return Health.status(ConnectorHealth.DEGRADED).withException(e).withDetail(HealthDetails.PRODUCT, PRODUCT_NAME).withDetail(HealthDetails.URL, address).build();
        }
    }

    /**
     * Asks the Weaviate instance for its version. The instance is already known to be ready at this point, so a failing, empty or slow answer only means that no version is
     * shown and must not change the status.
     *
     * @param wait how long to wait for the answer, which is what is left of the budget of the health check but at most the metadata timeout
     */
    private Optional<String> version(Duration wait) {
        if (wait.isZero() || wait.isNegative()) {
            // The readiness check used up the budget
            return Optional.empty();
        }
        try {
            return metadataLookup().get(wait.toMillis(), TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException _) {
            log.debug("Weaviate did not report its version within {}", wait);
        }
        catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        }
        catch (ExecutionException e) {
            log.debug("Could not read the version of Weaviate: {}", e.getMessage());
        }
        return Optional.empty();
    }

    private synchronized CompletableFuture<Optional<String>> metadataLookup() {
        if (metadataLookup == null || metadataLookup.isDone()) {
            metadataLookup = CompletableFuture.supplyAsync(this::readVersion, METADATA_EXECUTOR);
        }
        return metadataLookup;
    }

    private Optional<String> readVersion() {
        try {
            return HealthDetails.sanitizeVersion(client.meta().version());
        }
        catch (Exception e) {
            // Includes the NullPointerException of an answer without metadata
            log.debug("Could not read the version of Weaviate: {}", e.getMessage());
            return Optional.empty();
        }
    }
}
