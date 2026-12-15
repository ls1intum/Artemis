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
     * How long the version may take. It stays well below the deadline of the health page, so a slow answer only hides the version and a ready instance is still reported as UP.
     */
    static final Duration METADATA_TIMEOUT = Duration.ofSeconds(2);

    private static final Executor METADATA_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private final WeaviateClient client;

    private final WeaviateConfigurationProperties properties;

    private final Duration metadataTimeout;

    public WeaviateHealthIndicator(WeaviateClient client, WeaviateConfigurationProperties properties) {
        this(client, properties, METADATA_TIMEOUT);
    }

    WeaviateHealthIndicator(WeaviateClient client, WeaviateConfigurationProperties properties, Duration metadataTimeout) {
        this.client = client;
        this.properties = properties;
        this.metadataTimeout = metadataTimeout;
    }

    @Override
    public Health health() {
        String address = properties.scheme() + "://" + properties.httpHost() + ":" + properties.httpPort();
        try {
            if (client.isReady()) {
                Health.Builder up = Health.up().withDetail(HealthDetails.PRODUCT, PRODUCT_NAME).withDetail(HealthDetails.URL, address);
                version().ifPresent(version -> up.withDetail(HealthDetails.VERSION, version));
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
     * shown and must not change the status. The client has no short timeout of its own, so the call runs on its own thread and is given up after {@link #METADATA_TIMEOUT}.
     */
    private Optional<String> version() {
        CompletableFuture<Optional<String>> lookup = CompletableFuture.supplyAsync(this::readVersion, METADATA_EXECUTOR);
        try {
            return lookup.get(metadataTimeout.toMillis(), TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException _) {
            lookup.cancel(true);
            log.debug("Weaviate did not report its version within {}", metadataTimeout);
        }
        catch (InterruptedException _) {
            lookup.cancel(true);
            Thread.currentThread().interrupt();
        }
        catch (ExecutionException e) {
            log.debug("Could not read the version of Weaviate: {}", e.getMessage());
        }
        return Optional.empty();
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
