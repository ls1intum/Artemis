package de.tum.cit.aet.artemis.core.config.weaviate;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.testcontainers.weaviate.WeaviateContainer;

import de.tum.cit.aet.artemis.globalsearch.config.WeaviateClientConfiguration;
import de.tum.cit.aet.artemis.globalsearch.config.WeaviateConfigurationProperties;
import de.tum.cit.aet.artemis.globalsearch.service.weaviateclient.CollectionConfig;
import de.tum.cit.aet.artemis.globalsearch.service.weaviateclient.WeaviateClient;
import de.tum.cit.aet.artemis.shared.WeaviateTestContainerFactory;

/**
 * Integration tests for Weaviate client connectivity.
 * <p>
 * These tests verify that the Weaviate client can connect to a real Weaviate instance
 * and perform basic operations. No Spring context is loaded to keep overhead minimal.
 * <p>
 * Uses the shared Weaviate Testcontainer from {@link WeaviateTestContainerFactory}.
 * Skipped when Docker is not available or the container failed to start.
 * <p>
 * The Weaviate server version is defined in {@code gradle.properties} ({@code weaviate_server_version})
 * and passed into tests via {@code test.gradle}.
 *
 * @see <a href="https://docs.weaviate.io/weaviate/release-notes">Weaviate client/server compatibility matrix</a>
 */
@EnabledIf("isWeaviateAvailable")
class WeaviateClientIntegrationTest {

    private static final String TEST_COLLECTION_PREFIX = "TestArtemis_";

    private static final WeaviateContainer weaviate = WeaviateTestContainerFactory.getContainer();

    static boolean isWeaviateAvailable() {
        return weaviate != null && weaviate.isRunning();
    }

    @Test
    void testClientConnectsAndIsReady() throws Exception {
        String host = weaviate.getHost();
        int httpPort = weaviate.getMappedPort(8080);

        var properties = new WeaviateConfigurationProperties(true, host, httpPort, 50051, "http", TEST_COLLECTION_PREFIX, WeaviateConfigurationProperties.DEFAULT_VECTORIZER_MODULE,
                null, null, null);
        var config = new WeaviateClientConfiguration(properties);

        WeaviateClient client = config.weaviateClient();
        assertThat(client).isNotNull();
        assertThat(client.isReady()).isTrue();
    }

    @Test
    void testDirectLocalConnection() throws Exception {
        String host = weaviate.getHost();
        int httpPort = weaviate.getMappedPort(8080);

        WeaviateClient client = new WeaviateClient("http://" + host + ":" + httpPort, null);
        assertThat(client.isReady()).isTrue();
        client.verifyAccess();
    }

    @Test
    void testBasicCollectionOperations() throws Exception {
        String host = weaviate.getHost();
        int httpPort = weaviate.getMappedPort(8080);

        WeaviateClient client = new WeaviateClient("http://" + host + ":" + httpPort, null);
        String collectionName = "TestCollection";

        // Create a collection
        client.collections.create(collectionName, CollectionConfig.of(List.of(), false, false));

        // Verify it exists
        boolean exists = client.collections.exists(collectionName);
        assertThat(exists).isTrue();

        // Delete the collection
        client.collections.delete(collectionName);

        // Verify it no longer exists
        exists = client.collections.exists(collectionName);
        assertThat(exists).isFalse();
    }
}
