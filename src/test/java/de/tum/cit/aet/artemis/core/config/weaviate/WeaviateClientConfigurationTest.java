package de.tum.cit.aet.artemis.core.config.weaviate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;

import de.tum.cit.aet.artemis.globalsearch.config.WeaviateClientConfiguration;
import de.tum.cit.aet.artemis.globalsearch.config.WeaviateConfigurationProperties;
import de.tum.cit.aet.artemis.globalsearch.exception.WeaviateAuthenticationException;
import de.tum.cit.aet.artemis.globalsearch.exception.WeaviateConnectionException;
import de.tum.cit.aet.artemis.globalsearch.service.weaviateclient.WeaviateApiException;
import de.tum.cit.aet.artemis.globalsearch.service.weaviateclient.WeaviateClient;

/**
 * Tests for WeaviateClientConfiguration
 */
class WeaviateClientConfigurationTest {

    private static final String TEST_COLLECTION_PREFIX = "TestArtemis_";

    private static WeaviateClientConfiguration configuration(String host, int httpPort, String scheme, String apiKey) {
        return new WeaviateClientConfiguration(new WeaviateConfigurationProperties(true, host, httpPort, 50051, scheme, TEST_COLLECTION_PREFIX,
                WeaviateConfigurationProperties.DEFAULT_VECTORIZER_MODULE, null, apiKey, null));
    }

    @Test
    void testWeaviateClientCreationSecure() throws Exception {
        WeaviateClientConfiguration config = configuration("test-host", 443, "https", "secret-key");
        List<List<?>> constructorArguments = new ArrayList<>();

        // Mock the construction of the client to avoid an actual connection
        try (MockedConstruction<WeaviateClient> mockedClient = mockConstruction(WeaviateClient.class, (_, context) -> constructorArguments.add(context.arguments()))) {
            WeaviateClient client = config.weaviateClient();

            assertThat(client).isNotNull().isSameAs(mockedClient.constructed().getFirst());
            assertThat(constructorArguments).singleElement().asInstanceOf(LIST).containsExactly("https://test-host:443", "secret-key");
            verify(client).verifyAccess();
        }
    }

    @Test
    void testWeaviateClientCreationNonSecure() throws Exception {
        WeaviateClientConfiguration config = configuration("localhost", 8001, "http", null);
        List<List<?>> constructorArguments = new ArrayList<>();

        // Mock the construction of the client to avoid an actual connection
        try (MockedConstruction<WeaviateClient> mockedClient = mockConstruction(WeaviateClient.class, (_, context) -> constructorArguments.add(context.arguments()))) {
            WeaviateClient client = config.weaviateClient();

            assertThat(client).isNotNull().isSameAs(mockedClient.constructed().getFirst());
            // without a configured key the client is created for anonymous access
            assertThat(constructorArguments).singleElement().asInstanceOf(LIST).containsExactly("http://localhost:8001", null);
            verify(client).verifyAccess();
        }
    }

    @Test
    void testWeaviateClientConfigurationFailure() {
        WeaviateClientConfiguration config = configuration("invalid-host", 8001, "http", null);

        // The first request of the new client fails
        try (MockedConstruction<WeaviateClient> _ = mockConstruction(WeaviateClient.class,
                (client, _) -> doThrow(new RuntimeException("Connection failed")).when(client).verifyAccess())) {
            assertThatThrownBy(() -> config.weaviateClient()).isInstanceOf(WeaviateConnectionException.class).hasMessageContaining("Failed to configure Weaviate client")
                    .hasRootCauseMessage("Connection failed");
        }
    }

    @Test
    void testWeaviateClientAuthenticationFailure() {
        WeaviateClientConfiguration config = configuration("localhost", 8001, "http", null);

        // Weaviate answers the first request of the new client with HTTP 401
        try (MockedConstruction<WeaviateClient> _ = mockConstruction(WeaviateClient.class,
                (client, _) -> doThrow(new WeaviateApiException(401, "anonymous access not enabled")).when(client).verifyAccess())) {
            assertThatThrownBy(() -> config.weaviateClient()).isInstanceOf(WeaviateAuthenticationException.class).hasMessageContaining("Weaviate authentication failed")
                    .hasRootCauseMessage("HTTP 401: anonymous access not enabled");
        }
    }

    @Test
    void testWeaviateClientAuthenticationFailureNestedCause() {
        WeaviateClientConfiguration config = configuration("localhost", 8001, "http", null);

        // The HTTP 401 is the cause of the exception that the client throws
        try (MockedConstruction<WeaviateClient> _ = mockConstruction(WeaviateClient.class, (client, _) -> {
            RuntimeException wrapper = new RuntimeException("Client initialization failed", new WeaviateApiException(401, "anonymous access not enabled"));
            doThrow(wrapper).when(client).verifyAccess();
        })) {
            assertThatThrownBy(() -> config.weaviateClient()).isInstanceOf(WeaviateAuthenticationException.class);
        }
    }

}
