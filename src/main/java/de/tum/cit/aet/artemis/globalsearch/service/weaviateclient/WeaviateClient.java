package de.tum.cit.aet.artemis.globalsearch.service.weaviateclient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpMethod;

import tools.jackson.databind.JsonNode;

/**
 * A client for the parts of the Weaviate HTTP API that Artemis uses: the REST API for the schema, for single objects and
 * for scanning a collection, and the GraphQL API for searching, filtering and counting.
 * <p>
 * It replaces the Weaviate Java client, which talks gRPC and brings its own Netty with it. Everything here goes through
 * Spring's {@code RestClient}; the gRPC port of Weaviate is not used.
 * <p>
 * <b>Integers:</b> GraphQL returns an {@code int} property above {@link Integer#MAX_VALUE} as null, although it stores,
 * filters and sorts by it correctly. Reads that can avoid GraphQL (one object by id, a scan) use REST, which returns every
 * value; a property that a search has to return must stay below that bound (database ids do).
 */
public class WeaviateClient {

    /** The collections of the Weaviate instance. */
    public final Collections collections;

    private final WeaviateTransport transport;

    /** Collection name to the data type of each of its properties; filled on first use, dropped when the collection changes. */
    private final Map<String, Map<String, String>> propertyTypes = new ConcurrentHashMap<>();

    /**
     * @param baseUrl the address of Weaviate, such as {@code http://localhost:8001}
     * @param apiKey  the API key, or null if Weaviate allows anonymous access
     */
    public WeaviateClient(String baseUrl, @Nullable String apiKey) {
        this.transport = new WeaviateTransport(baseUrl, apiKey);
        this.collections = new Collections();
    }

    /**
     * @return whether Weaviate answers that it can take requests
     * @throws IOException if no response arrived
     */
    public boolean isReady() throws IOException {
        return transport.exchange(HttpMethod.GET, "/v1/.well-known/ready", null).isSuccess();
    }

    /**
     * Asks for the schema, which needs a valid API key if Weaviate requires one; the readiness endpoint does not.
     *
     * @throws IOException          if no response arrived
     * @throws WeaviateApiException if Weaviate refuses the request, for example with status 401
     */
    public void verifyAccess() throws IOException {
        transport.send(HttpMethod.GET, "/v1/schema", null);
    }

    WeaviateTransport transport() {
        return transport;
    }

    /**
     * @param collectionName the stored name of a collection
     * @return the data type of each property, in the order of the schema
     */
    Map<String, String> propertyTypes(String collectionName) {
        return propertyTypes.computeIfAbsent(collectionName, name -> {
            try {
                Map<String, String> types = new LinkedHashMap<>();
                collections.getConfig(name).ifPresent(config -> config.properties().forEach(property -> types.put(property.propertyName(), property.dataType())));
                return types;
            }
            catch (IOException exception) {
                throw new WeaviateApiException(exception.getMessage(), exception);
            }
        });
    }

    void forgetPropertyTypes(String collectionName) {
        propertyTypes.remove(collectionName);
    }

    /**
     * The schema operations.
     */
    public final class Collections {

        private Collections() {
        }

        /**
         * @param collectionName the name of a collection
         * @return a handle for the objects of that collection, whether or not it exists
         */
        public CollectionHandle use(String collectionName) {
            return new CollectionHandle(WeaviateClient.this, GraphQl.collection(collectionName));
        }

        public boolean exists(String collectionName) throws IOException {
            return getConfig(collectionName).isPresent();
        }

        /**
         * Creates a collection whose vectors the writer provides.
         *
         * @param collectionName the name of the new collection
         * @param config         its configuration
         * @throws WeaviateApiException if Weaviate refuses, for example because the collection already exists
         */
        public void create(String collectionName, CollectionConfig config) throws IOException {
            String name = GraphQl.collection(collectionName);
            Map<String, Object> vectorIndexConfig = new LinkedHashMap<>();
            if (config.multiVector()) {
                vectorIndexConfig.put("multivector", Map.of("enabled", true, "aggregation", "maxSim"));
            }
            Map<String, Object> vector = new LinkedHashMap<>();
            vector.put("vectorizer", Map.of("none", Map.of()));
            vector.put("vectorIndexType", "hnsw");
            vector.put("vectorIndexConfig", vectorIndexConfig);

            List<Map<String, Object>> properties = new ArrayList<>();
            config.properties().forEach(property -> properties.add(property.toJson()));
            for (CollectionConfig.Reference reference : config.referenceTo()) {
                properties.add(Map.of("name", GraphQl.name(reference.name()), "dataType", List.of(GraphQl.collection(reference.targetCollection()))));
            }

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("class", name);
            body.put("vectorConfig", Map.of(Vectors.DEFAULT_NAME, vector));
            body.put("invertedIndexConfig", Map.of("indexNullState", config.indexNulls()));
            body.put("properties", properties);
            transport.send(HttpMethod.POST, "/v1/schema", body);
            forgetPropertyTypes(name);
        }

        /**
         * @param collectionName the name of a collection
         * @return its configuration, or empty if the collection does not exist
         */
        public Optional<CollectionConfig> getConfig(String collectionName) throws IOException {
            WeaviateTransport.Response response = transport.exchange(HttpMethod.GET, "/v1/schema/" + GraphQl.collection(collectionName), null);
            if (response.status() == 404) {
                return Optional.empty();
            }
            JsonNode body = response.body();
            if (!response.isSuccess() || body == null) {
                throw new WeaviateApiException(response.status(), body == null ? "no schema" : body.toString());
            }
            return Optional.of(parseConfig(body));
        }

        public void delete(String collectionName) throws IOException {
            String name = GraphQl.collection(collectionName);
            transport.send(HttpMethod.DELETE, "/v1/schema/" + name, null);
            forgetPropertyTypes(name);
        }

        private static CollectionConfig parseConfig(JsonNode schema) {
            List<Property> properties = new ArrayList<>();
            List<CollectionConfig.Reference> references = new ArrayList<>();
            for (JsonNode property : schema.path("properties")) {
                String name = property.path("name").asString();
                String dataType = property.path("dataType").path(0).asString();
                if (!dataType.isEmpty() && Character.isUpperCase(dataType.charAt(0))) {
                    references.add(new CollectionConfig.Reference(name, dataType));
                    continue;
                }
                properties.add(new Property(name, dataType, booleanOrNull(property.get("indexSearchable")), booleanOrNull(property.get("indexFilterable")),
                        property.hasNonNull("tokenization") ? property.get("tokenization").asString() : null));
            }
            boolean selfProvided = true;
            boolean multiVector = false;
            JsonNode vectorConfig = schema.path("vectorConfig");
            if (vectorConfig.isObject()) {
                for (JsonNode vector : vectorConfig) {
                    JsonNode vectorizer = vector.path("vectorizer");
                    selfProvided &= vectorizer.isObject() && vectorizer.size() == 1 && vectorizer.has("none");
                    multiVector |= vector.path("vectorIndexConfig").path("multivector").path("enabled").asBoolean(false);
                }
            }
            else {
                // a collection of the older layout with one unnamed vector
                selfProvided = "none".equals(schema.path("vectorizer").asString("none"));
                multiVector = schema.path("vectorIndexConfig").path("multivector").path("enabled").asBoolean(false);
            }
            boolean indexNulls = schema.path("invertedIndexConfig").path("indexNullState").asBoolean(false);
            return new CollectionConfig(properties, selfProvided, multiVector, indexNulls, references);
        }

        private static @Nullable Boolean booleanOrNull(@Nullable JsonNode node) {
            return node == null || node.isNull() ? null : node.asBoolean();
        }
    }
}
