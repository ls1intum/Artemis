package de.tum.cit.aet.artemis.globalsearch.config;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.util.StringUtils;

import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignment;
import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignments;
import de.tum.cit.aet.artemis.globalsearch.exception.WeaviateAuthenticationException;
import de.tum.cit.aet.artemis.globalsearch.exception.WeaviateConnectionException;
import de.tum.cit.aet.artemis.globalsearch.service.weaviateclient.WeaviateClient;

/**
 * Configuration for Weaviate client
 */
@Lazy
@Configuration
@Conditional(WeaviateEnabled.class)
@EnableConfigurationProperties(WeaviateConfigurationProperties.class)
public class WeaviateClientConfiguration implements LlmPresetAssignments {

    private static final Logger log = LoggerFactory.getLogger(WeaviateClientConfiguration.class);

    private final WeaviateConfigurationProperties weaviateProperties;

    public WeaviateClientConfiguration(WeaviateConfigurationProperties weaviateProperties) {
        this.weaviateProperties = weaviateProperties;
    }

    /**
     * Hybrid search computes vectors with the preset assigned under {@code artemis.weaviate.embedding-llm-preset}; keyword-only search needs none.
     */
    @Override
    public List<LlmPresetAssignment> llmPresetAssignments() {
        if (!SupportedVectorizer.TEXT2VEC_OPENAI.configValue().equals(weaviateProperties.vectorizerModule())) {
            return List.of();
        }
        return List.of(LlmPresetAssignment.ofSingle("artemis.weaviate.embedding-llm-preset", weaviateProperties.embeddingLlmPreset(), LlmPresetAssignment.Usage.EMBEDDING));
    }

    /**
     * Creates and configures a Weaviate client bean.
     * Configuration validation is handled by {@link de.tum.cit.aet.artemis.core.config.ConfigurationValidator#validateWeaviateConfiguration()}.
     * <p>
     * Weaviate never calls the embedding endpoint: Artemis computes all vectors itself (see
     * {@link de.tum.cit.aet.artemis.globalsearch.service.embedding.SearchableEntityEmbeddingClient}), so the client sends no
     * embedding key to Weaviate.
     * <p>
     * When {@code api-key} is configured, the client authenticates against the Weaviate
     * server using API key authentication (see <a href="https://docs.weaviate.io/deploy/configuration/authentication#api-key-authentication">Weaviate docs</a>).
     *
     * @return the configured WeaviateClient instance
     * @throws WeaviateConnectionException if the connection to Weaviate fails
     */
    @Bean
    @ConditionalOnProperty(name = "artemis.openapi-docs-generation", havingValue = "false", matchIfMissing = true)
    public WeaviateClient weaviateClient() {
        try {
            boolean hasApiKey = StringUtils.hasText(weaviateProperties.apiKey());
            String baseUrl = weaviateProperties.scheme() + "://" + weaviateProperties.httpHost() + ":" + weaviateProperties.httpPort();
            WeaviateClient client = new WeaviateClient(baseUrl, hasApiKey ? weaviateProperties.apiKey() : null);
            if (hasApiKey) {
                log.debug("Configured Weaviate client with API key authentication");
            }
            // The readiness endpoint answers without a key, so a wrong key would only show on the first search.
            client.verifyAccess();
            verifyReadiness(client);
            return client;
        }
        catch (Exception exception) {
            log.error("Failed to configure Weaviate client for {}://{}:{}", weaviateProperties.scheme(), weaviateProperties.httpHost(), weaviateProperties.httpPort(), exception);
            if (isAuthenticationError(exception)) {
                throw new WeaviateAuthenticationException("Weaviate authentication failed", exception, weaviateProperties.httpHost(), weaviateProperties.httpPort(),
                        weaviateProperties.secure());
            }
            throw new WeaviateConnectionException("Failed to configure Weaviate client", exception, weaviateProperties.httpHost(), weaviateProperties.httpPort(),
                    weaviateProperties.grpcPort(), weaviateProperties.secure());
        }
    }

    /**
     * Checks whether the exception (or any exception in its cause chain) indicates
     * an HTTP 401 authentication error from Weaviate.
     */
    private boolean isAuthenticationError(Throwable exception) {
        Throwable current = exception;
        while (current != null) {
            if (current.getMessage() != null && current.getMessage().contains("HTTP 401")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    /**
     * Verifies that the Weaviate server is ready to accept requests.
     * The access check before it already reached the server; this is an additional readiness check.
     * A transient readiness failure is logged but does not destroy the client.
     */
    private void verifyReadiness(WeaviateClient client) {
        try {
            if (client.isReady()) {
                log.info("Connected to Weaviate at {}://{}:{}", weaviateProperties.scheme(), weaviateProperties.httpHost(), weaviateProperties.httpPort());
            }
            else {
                log.warn("Weaviate client created but server is not ready at {}://{}:{}", weaviateProperties.scheme(), weaviateProperties.httpHost(),
                        weaviateProperties.httpPort());
            }
        }
        catch (Exception readinessException) {
            log.warn("Could not verify Weaviate readiness at {}://{}:{}: {}", weaviateProperties.scheme(), weaviateProperties.httpHost(), weaviateProperties.httpPort(),
                    readinessException.getMessage());
        }
    }

}
