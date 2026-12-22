package de.tum.cit.aet.artemis.plagiarism.config;

import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

import de.tum.cit.aet.artemis.core.dto.health.HealthMetricDTO;
import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;
import de.tum.cit.aet.jplag.JplagClient;

/**
 * Reports whether a JPlag worker is alive. Without one, a plagiarism check is rejected with a 503, and the administrator sees that here before an instructor runs into it.
 * A server that runs the analysis itself has no workers to count. It reports that it is up, unless the engine it needs is missing.
 */
public class JPlagWorkerHealthIndicator implements HealthIndicator {

    private static final String LIVE_WORKERS_METRIC = "jplagWorkers";

    private final JplagClient client;

    public JPlagWorkerHealthIndicator(JplagClient client) {
        this.client = client;
    }

    @Override
    public Health health() {
        try {
            OptionalInt workers = client.liveWorkers();
            if (workers.isEmpty()) {
                return client.problem().map(problem -> Health.status(ConnectorHealth.DEGRADED).withDetail("mode", "embedded").withDetail("error", problem).build())
                        .orElseGet(() -> Health.up().withDetail("mode", "embedded").build());
            }
            int alive = workers.getAsInt();
            Health.Builder health = alive > 0 ? Health.up() : Health.status(ConnectorHealth.DEGRADED).withDetail("error", "No JPlag worker is alive, plagiarism checks fail");
            return health.withDetail(HealthDetails.METRICS, List.of(HealthMetricDTO.count(LIVE_WORKERS_METRIC, alive))).build();
        }
        catch (RuntimeException error) {
            return new ConnectorHealth(false, Map.of(), error).asOptionalActuatorHealth();
        }
    }
}
