package de.tum.cit.aet.artemis.core.service.connectors;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.web.client.RestClientException;

import de.tum.cit.aet.artemis.core.service.PlantUmlClientService;

/** Checks that the core node can validate a known diagram through its configured renderer route. */
public class PlantUmlHealthIndicator implements HealthIndicator {

    private final PlantUmlClientService client;

    public PlantUmlHealthIndicator(PlantUmlClientService client) {
        this.client = client;
    }

    @Override
    public Health health() {
        try {
            if (client.isValid("@startuml\nclass Probe\n@enduml")) {
                return Health.up().build();
            }
            return Health.status(ConnectorHealth.DEGRADED).withDetail("error", "The renderer rejected the probe diagram").build();
        }
        catch (RestClientException | IllegalArgumentException error) {
            return new ConnectorHealth(error).asOptionalActuatorHealth();
        }
    }
}
