package de.tum.cit.aet.artemis.modeling.apollon;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import de.tum.cit.aet.artemis.core.connector.apollon.ApollonRequestMockProvider;
import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;
import de.tum.cit.aet.artemis.modeling.service.apollon.ApollonHealthIndicator;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class ApollonHealthIndicatorTest extends AbstractSpringIntegrationIndependentTest {

    @Autowired
    private ApollonRequestMockProvider apollonRequestMockProvider;

    @Autowired
    private ApollonHealthIndicator apollonHealthIndicator;

    @BeforeEach
    void initTestCase() {
        apollonRequestMockProvider.enableMockingOfRequests();
    }

    @AfterEach
    void tearDown() throws Exception {
        apollonRequestMockProvider.reset();
    }

    @Test
    void healthUp() {
        apollonRequestMockProvider.mockStatus(true);
        final Health health = apollonHealthIndicator.health();
        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry(HealthDetails.PRODUCT, "Apollon converter").containsKey(HealthDetails.URL);
    }

    @Test
    void healthUp_reportsTheVersionOfTheServer() {
        apollonRequestMockProvider.mockStatusWithBody("{\"status\":\"OK\",\"version\":\"5.6.0\"}");
        final Health health = apollonHealthIndicator.health();
        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry(HealthDetails.VERSION, "5.6.0");
    }

    @Test
    void healthUp_withoutVersion_forAnOlderServerThatAnswersWithPlainText() {
        apollonRequestMockProvider.mockStatus(true);
        final Health health = apollonHealthIndicator.health();
        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).doesNotContainKey(HealthDetails.VERSION);
    }

    @ParameterizedTest
    @ValueSource(strings = { "{\"status\":\"OK\"}", "{\"status\":\"OK\",\"version\":null}", "{\"status\":\"OK\",\"version\":\"  \"}", "{\"version\":{\"major\":5}}", "[]", "null",
            "<html><body>OK</body></html>", "{\"status\":" })
    void healthUp_withoutVersion_forAnAnswerThatCarriesNoUsableVersion(String body) {
        // A server that predates the version, a proxy that answers with a page and a truncated body must neither fail the check nor make up a version
        apollonRequestMockProvider.mockStatusWithBody(body);

        final Health health = apollonHealthIndicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).doesNotContainKey(HealthDetails.VERSION).doesNotContainKey("error");
        assertThat(health.getDetails()).containsEntry(HealthDetails.PRODUCT, "Apollon converter");
    }

    @Test
    void healthUp_withoutVersion_forAnEmptyAnswer() {
        apollonRequestMockProvider.mockStatusWithBody("");

        final Health health = apollonHealthIndicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).doesNotContainKey(HealthDetails.VERSION);
    }

    @Test
    void healthDegraded() {
        apollonRequestMockProvider.mockStatus(false);
        final Health health = apollonHealthIndicator.health();
        assertThat(health.getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
    }

    @Test
    void healthDegraded_whenConversionUrlIsBlank_withoutThrowing() {
        // The production client converts the URI with toURL(), which throws an IllegalArgumentException for a relative URI. A misconfigured optional system must not fail the
        // health request.
        var indicator = new ApollonHealthIndicator(RestClient.builder().requestFactory(new SimpleClientHttpRequestFactory()).build());
        ReflectionTestUtils.setField(indicator, "apollonConversionUrl", "");

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
        assertThat(health.getDetails().get("error").toString()).contains("URI is not absolute");
    }
}
