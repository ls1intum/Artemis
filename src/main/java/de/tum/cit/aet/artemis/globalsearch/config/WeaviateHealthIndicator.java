package de.tum.cit.aet.artemis.globalsearch.config;

import java.util.Optional;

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

    private final WeaviateClient client;

    private final WeaviateConfigurationProperties properties;

    public WeaviateHealthIndicator(WeaviateClient client, WeaviateConfigurationProperties properties) {
        this.client = client;
        this.properties = properties;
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
     * Asks the Weaviate instance for its version. The instance is already known to be ready at this point, so a failing or empty answer only means that no version is shown
     * and must not change the status.
     */
    private Optional<String> version() {
        try {
            return HealthDetails.sanitizeVersion(client.meta().version());
        }
        catch (Exception e) {
            log.debug("Could not read the version of Weaviate: {}", e.getMessage());
            return Optional.empty();
        }
    }
}
