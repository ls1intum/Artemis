package de.tum.cit.aet.artemis.core.service.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;

import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import de.tum.cit.aet.artemis.core.config.RestClientConfiguration;
import de.tum.cit.aet.artemis.core.config.llm.LlmConfiguration;
import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;

class LogosHealthIndicatorTest {

    private static final String HEALTH_URL = "https://logos.example.org:8080/health";

    private final RestClient.Builder builder = new RestClientConfiguration().shortTimeoutLogosRestClient(RestClient.builder()).mutate();

    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    private final ApplicationContextRunner context = new ApplicationContextRunner().withPropertyValues("spring.profiles.active=core")
            .withUserConfiguration(LlmConfiguration.class, LogosHealthIndicator.class).withBean("shortTimeoutLogosRestClient", RestClient.class, builder::build);

    private final ApplicationContextRunner configured = context.withPropertyValues("artemis.llm.endpoints.logos.base-url=https://logos.example.org:8080/v1",
            "artemis.llm.endpoints.logos.api-key=secret", "artemis.llm.endpoints.logos.custom-headers.X-Custom=private");

    @Test
    void skipsOtherProviders() {
        context.withPropertyValues("artemis.llm.endpoints.other.base-url=https://other.example.org/v1").run(ctx -> assertThat(ctx).doesNotHaveBean(LogosHealthIndicator.class));
    }

    @Test
    void reportsVersionWithoutSendingCredentials() {
        server.expect(requestTo(HEALTH_URL)).andExpect(headerDoesNotExist("Authorization")).andExpect(headerDoesNotExist("X-Custom"))
                .andRespond(withSuccess("{\"status\":\"UP\",\"version\":\"v1.2.3\",\"local_models\":\"UP\"}", MediaType.APPLICATION_JSON));
        configured.run(ctx -> {
            var health = ctx.getBean(LogosHealthIndicator.class).health();
            assertThat(health.getStatus()).isEqualTo(Status.UP);
            assertThat(health.getDetails()).containsEntry(HealthDetails.VERSION, "v1.2.3").containsEntry(HealthDetails.PRODUCT, "Logos").containsEntry(HealthDetails.URL,
                    HEALTH_URL);
        });
        server.verify();
    }

    @Test
    void supportsOlderLogosWithoutVersion() {
        server.expect(requestTo(HEALTH_URL)).andRespond(withSuccess("{\"status\":\"UP\"}", MediaType.APPLICATION_JSON));
        configured.run(ctx -> {
            var health = ctx.getBean(LogosHealthIndicator.class).health();
            assertThat(health.getStatus()).isEqualTo(Status.UP);
            assertThat(health.getDetails()).doesNotContainKey(HealthDetails.VERSION);
        });
    }

    @Test
    void retainsVersionDuringAnOutage() {
        server.expect(requestTo(HEALTH_URL))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).contentType(MediaType.APPLICATION_JSON).body("{\"status\":\"DOWN\",\"version\":\"v1.2.3\"}"));
        configured.run(ctx -> {
            var health = ctx.getBean(LogosHealthIndicator.class).health();
            assertThat(health.getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
            assertThat(health.getDetails()).containsEntry(HealthDetails.VERSION, "v1.2.3");
        });
    }

    @Test
    void emptyResponseDegradesTheService() {
        server.expect(requestTo(HEALTH_URL)).andRespond(withSuccess());
        configured.run(ctx -> assertThat(ctx.getBean(LogosHealthIndicator.class).health().getStatus()).isEqualTo(ConnectorHealth.DEGRADED));
    }

    @Test
    void timeoutOnlyDegradesTheService() {
        server.expect(requestTo(HEALTH_URL)).andRespond(withException(new SocketTimeoutException()));
        configured.run(ctx -> assertThat(ctx.getBean(LogosHealthIndicator.class).health().getStatus()).isEqualTo(ConnectorHealth.DEGRADED));
    }
}
