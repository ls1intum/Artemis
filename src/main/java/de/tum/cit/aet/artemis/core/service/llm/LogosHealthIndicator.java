package de.tum.cit.aet.artemis.core.service.llm;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.URI;
import java.util.HashMap;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import de.tum.cit.aet.artemis.core.config.llm.LlmProperties;
import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;

/**
 * Checks the public Logos health endpoint on the same origin as the configured inference API.
 * The probe sends neither the model API key nor custom inference headers.
 */
@Component
@Lazy
@Profile(PROFILE_CORE)
@ConditionalOnProperty("artemis.llm.endpoints.logos.base-url")
public class LogosHealthIndicator implements HealthIndicator {

    private final RestClient client;

    private final URI healthUri;

    public LogosHealthIndicator(@Qualifier("shortTimeoutLogosRestClient") RestClient client, LlmProperties properties) {
        this.client = client;
        this.healthUri = URI.create(properties.endpoints().get("logos").baseUrl()).resolve("/health");
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LogosHealth(String status, String version) {
    }

    @Override
    public Health health() {
        var details = new HashMap<String, Object>();
        details.put(HealthDetails.PRODUCT, "Logos");
        details.put(HealthDetails.URL, healthUri.toString());
        try {
            var response = client.get().uri(healthUri).retrieve().onStatus(HttpStatus.SERVICE_UNAVAILABLE::equals, (_, _) -> {
                // Keep reading the health payload because Logos still reports its version on HTTP 503.
            }).toEntity(LogosHealth.class);
            var body = response.getBody();
            if (body != null) {
                HealthDetails.sanitizeVersion(body.version()).ifPresent(version -> details.put(HealthDetails.VERSION, version));
                return new ConnectorHealth(response.getStatusCode().is2xxSuccessful() && "UP".equals(body.status()), details).asOptionalActuatorHealth();
            }
        }
        catch (RestClientException ex) {
            details.put("error", "Could not read Logos health");
        }
        return new ConnectorHealth(false, details).asOptionalActuatorHealth();
    }
}
