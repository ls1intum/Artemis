package de.tum.cit.aet.artemis.athena.service.connectors;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import de.tum.cit.aet.artemis.athena.AbstractAthenaTest;
import de.tum.cit.aet.artemis.athena.config.AthenaHealthIndicator;
import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;

class AthenaHealthIndicatorTest extends AbstractAthenaTest {

    private static final String MODULE_EXAMPLE = "module_example";

    private static final String GREEN_CIRCLE = "\uD83D\uDFE2"; // unicode green circle 🟢

    private static final String RED_CIRCLE = "\uD83D\uDD34"; // unicode red circle 🔴

    @Autowired
    private AthenaHealthIndicator athenaHealthIndicator;

    @Test
    void healthUp() {
        athenaRequestMockProvider.mockHealthStatusSuccess(true);
        final Health health = athenaHealthIndicator.health();
        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails().get(MODULE_EXAMPLE).toString()).contains(GREEN_CIRCLE);
        athenaRequestMockProvider.verify();
    }

    @Test
    void theAddressOfAModuleIsShownWithoutItsParameters() {
        athenaRequestMockProvider.mockHealthStatusSuccess(true);
        final Health health = athenaHealthIndicator.health();
        assertThat(health.getDetails().get(MODULE_EXAMPLE).toString()).contains("http://localhost:5001").doesNotContain("module-secret").doesNotContain("token");
        athenaRequestMockProvider.verify();
    }

    @Test
    void reportsTheVersionThatAthenaAnnounces() {
        athenaRequestMockProvider.mockHealthStatusSuccess(true, "2.1.0");
        final Health health = athenaHealthIndicator.health();
        assertThat(health.getDetails()).containsEntry(HealthDetails.PRODUCT, "Athena").containsEntry(HealthDetails.VERSION, "2.1.0");
        athenaRequestMockProvider.verify();
    }

    @Test
    void anAthenaWithoutVersionIsStillShown() {
        athenaRequestMockProvider.mockHealthStatusSuccess(true);
        final Health health = athenaHealthIndicator.health();
        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry(HealthDetails.PRODUCT, "Athena").doesNotContainKey(HealthDetails.VERSION);
        athenaRequestMockProvider.verify();
    }

    @Test
    void healthUpExampleModuleDown() {
        athenaRequestMockProvider.mockHealthStatusSuccess(false);
        final Health health = athenaHealthIndicator.health();
        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails().get(MODULE_EXAMPLE).toString()).contains(RED_CIRCLE);
        athenaRequestMockProvider.verify();
    }

    @Test
    void healthDegraded() {
        athenaRequestMockProvider.mockHealthStatusFailure();
        final Health health = athenaHealthIndicator.health();
        assertThat(health.getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
        athenaRequestMockProvider.verify();
    }
}
