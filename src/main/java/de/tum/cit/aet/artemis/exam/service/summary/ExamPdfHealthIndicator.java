package de.tum.cit.aet.artemis.exam.service.summary;

import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.exam.config.ExamPdfEnabled;

/**
 * Pings the exam PDF renderer. It is an optional system: without it the PDF export of the exam summary fails, but the exam itself is not affected, so
 * a failed check reports {@code DEGRADED}.
 */
@Component
@Lazy
@Conditional(ExamPdfEnabled.class)
public class ExamPdfHealthIndicator implements HealthIndicator {

    private final RestClient shortTimeoutRestClient;

    private final JsonMapper objectMapper = JsonObjectMapper.get();

    private final String url;

    public ExamPdfHealthIndicator(@Qualifier("shortTimeoutExamPdfRestClient") RestClient shortTimeoutRestClient, @Value("${artemis.exam-pdf.url}") String url) {
        this.shortTimeoutRestClient = shortTimeoutRestClient;
        this.url = url;
    }

    @Override
    public Health health() {
        Map<String, Object> additionalInfo = new HashMap<>();
        additionalInfo.put(HealthDetails.URL, url);
        additionalInfo.put(HealthDetails.PRODUCT, "Exam PDF renderer (Typst)");
        ConnectorHealth health;
        try {
            ResponseEntity<String> response = shortTimeoutRestClient.get().uri(url + "/health").retrieve().toEntity(String.class);
            HealthDetails.versionFromJson(objectMapper, response.getBody()).ifPresent(version -> additionalInfo.put(HealthDetails.VERSION, version));
            health = new ConnectorHealth(response.getStatusCode().is2xxSuccessful(), additionalInfo);
        }
        catch (RestClientException | IllegalArgumentException error) {
            // An IllegalArgumentException means that the configured URL is not an absolute URL, for example blank.
            health = new ConnectorHealth(false, additionalInfo, error);
        }
        return health.asOptionalActuatorHealth();
    }
}
