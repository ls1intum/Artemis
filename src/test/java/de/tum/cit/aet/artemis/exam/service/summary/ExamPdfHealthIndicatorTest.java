package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;

class ExamPdfHealthIndicatorTest {

    private MockRestServiceServer server;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        restClient = builder.build();
    }

    @Test
    void health_ofARunningRenderer_isUpAndNamesTheVersion() {
        server.expect(requestTo("http://exam-pdf:8080/health")).andRespond(withSuccess("{\"status\":\"ok\",\"version\":\"0.15.1\"}", MediaType.APPLICATION_JSON));

        var health = new ExamPdfHealthIndicator(restClient, "http://exam-pdf:8080").health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry(HealthDetails.VERSION, "0.15.1").containsEntry(HealthDetails.URL, "http://exam-pdf:8080");
    }

    @Test
    void health_ofAFailingRenderer_isDegradedBecauseTheExamItselfWorks() {
        server.expect(requestTo("http://exam-pdf:8080/health")).andRespond(withServerError());

        assertThat(new ExamPdfHealthIndicator(restClient, "http://exam-pdf:8080").health().getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
    }

    @Test
    void health_withoutAUrl_isDegraded() {
        assertThat(new ExamPdfHealthIndicator(RestClient.create(), "").health().getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
    }
}
