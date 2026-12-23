package de.tum.cit.aet.artemis.core.service.connectors;

import java.util.Map;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.web.client.RestClientException;

import de.tum.cit.aet.artemis.core.service.PlantUmlClientService;

/**
 * Checks that the core node can validate a known diagram through its configured renderer route. Every status carries the address of the renderer, because with a services
 * node the administrator must see which host a core calls.
 */
public class PlantUmlHealthIndicator implements HealthIndicator {

    private final PlantUmlClientService client;

    private final String url;

    public PlantUmlHealthIndicator(PlantUmlClientService client, String url) {
        this.client = client;
        this.url = url;
    }

    @Override
    public Health health() {
        try {
            if (client.isValid("@startuml\nclass Probe\n@enduml")) {
                return Health.up().withDetail(HealthDetails.URL, url).build();
            }
            return Health.status(ConnectorHealth.DEGRADED).withDetail(HealthDetails.URL, url).withDetail("error", "The renderer rejected the probe diagram").build();
        }
        catch (RestClientException | IllegalArgumentException error) {
            return new ConnectorHealth(false, Map.of(HealthDetails.URL, url), error).asOptionalActuatorHealth();
        }
    }
}
