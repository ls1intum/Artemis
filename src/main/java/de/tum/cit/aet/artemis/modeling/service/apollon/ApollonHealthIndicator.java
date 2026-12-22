package de.tum.cit.aet.artemis.modeling.service.apollon;

import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.modeling.config.ApollonEnabled;

@Component
@Lazy
@Conditional(ApollonEnabled.class)
public class ApollonHealthIndicator implements HealthIndicator {

    private final RestClient shortTimeoutRestClient;

    private final JsonMapper objectMapper = JsonObjectMapper.get();

    @Value("${artemis.apollon.conversion-service-url}")
    private String apollonConversionUrl;

    public ApollonHealthIndicator(@Qualifier("shortTimeoutApollonRestClient") RestClient shortTimeoutRestClient) {
        this.shortTimeoutRestClient = shortTimeoutRestClient;
    }

    /**
     * Ping Apollon at /status and check if the service is available.
     */
    @Override
    public Health health() {
        Map<String, Object> additionalInfo = new HashMap<>();
        additionalInfo.put(HealthDetails.URL, apollonConversionUrl);
        additionalInfo.put(HealthDetails.PRODUCT, "Apollon converter");
        ConnectorHealth health;
        try {
            ResponseEntity<String> response = shortTimeoutRestClient.get().uri(apollonConversionUrl + "/api/converter/status").retrieve().toEntity(String.class);
            HttpStatusCode statusCode = response.getStatusCode();
            HealthDetails.versionFromJson(objectMapper, response.getBody()).ifPresent(version -> additionalInfo.put(HealthDetails.VERSION, version));
            health = new ConnectorHealth(statusCode.is2xxSuccessful(), additionalInfo);
        }
        catch (RestClientException | IllegalArgumentException error) {
            // An IllegalArgumentException means that the configured URL is not an absolute URL, for example blank. As an optional system, Apollon
            // reports DEGRADED for that and does not fail the whole health request.
            health = new ConnectorHealth(false, additionalInfo, error);
        }

        return health.asOptionalActuatorHealth();
    }
}
