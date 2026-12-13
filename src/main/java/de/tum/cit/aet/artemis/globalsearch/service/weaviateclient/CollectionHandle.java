package de.tum.cit.aet.artemis.globalsearch.service.weaviateclient;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpMethod;

import tools.jackson.databind.JsonNode;

/**
 * The objects of one collection: {@link #query} reads, {@link #data} writes, {@link #aggregate} counts and {@link #config}
 * changes the schema of the collection.
 */
public final class CollectionHandle {

    /** The data types that a GraphQL query can select without a sub-selection. */
    private static final Set<String> SCALAR_TYPES = Set.of("text", "string", "int", "number", "boolean", "date", "uuid");

    public final Query query = new Query();

    public final Data data = new Data();

    public final Aggregate aggregate = new Aggregate();

    public final Config config = new Config();

    private final WeaviateClient client;

    private final String name;

    CollectionHandle(WeaviateClient client, String name) {
        this.client = client;
        this.name = name;
    }

    /**
     * @return the name under which Weaviate stores the collection
     */
    public String collectionName() {
        return name;
    }

    /**
     * Walks the whole collection in the order of the object ids, one page per request, as far as the stream is consumed.
     * It reads through the REST API, which returns integers of any size.
     *
     * @param pageSize         the number of objects per request
     * @param afterUuid        the id after which to start, or null to start at the beginning
     * @param returnProperties the properties to return
     * @return the objects after the cursor
     */
    public Stream<WeaviateObject> paginate(int pageSize, @Nullable String afterUuid, List<String> returnProperties) {
        Iterator<WeaviateObject> iterator = new Iterator<>() {

            private Iterator<WeaviateObject> page = List.<WeaviateObject>of().iterator();

            private @Nullable String cursor = afterUuid;

            private boolean exhausted;

            @Override
            public boolean hasNext() {
                while (!page.hasNext() && !exhausted) {
                    List<WeaviateObject> objects = listPage(pageSize, cursor, returnProperties);
                    exhausted = objects.size() < pageSize;
                    if (!objects.isEmpty()) {
                        cursor = objects.getLast().uuid();
                    }
                    page = objects.iterator();
                }
                return page.hasNext();
            }

            @Override
            public WeaviateObject next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                return page.next();
            }
        };
        return StreamSupport.stream(Spliterators.spliteratorUnknownSize(iterator, Spliterator.ORDERED | Spliterator.NONNULL), false);
    }

    private List<WeaviateObject> listPage(int pageSize, @Nullable String afterUuid, List<String> returnProperties) {
        // an empty cursor starts at the first id; without the parameter Weaviate would not use the cursor order at all
        String path = "/v1/objects?class=" + name + "&limit=" + pageSize + "&after=" + (afterUuid == null ? "" : UUID.fromString(afterUuid));
        try {
            JsonNode body = client.transport().send(HttpMethod.GET, path, null);
            List<WeaviateObject> objects = new ArrayList<>();
            if (body != null) {
                for (JsonNode object : body.path("objects")) {
                    objects.add(fromRest(object, returnProperties));
                }
            }
            return objects;
        }
        catch (IOException exception) {
            throw new WeaviateApiException(exception.getMessage(), exception);
        }
    }

    private String objectPath(String uuid) {
        // the id becomes part of the path, so it has to be an id
        return "/v1/objects/" + name + "/" + UUID.fromString(uuid);
    }

    // ---------------------------------------------------------------- reading results

    private WeaviateObject fromRest(JsonNode object, @Nullable List<String> returnProperties) {
        Map<String, String> types = client.propertyTypes(name);
        Map<String, Object> properties = new LinkedHashMap<>();
        JsonNode stored = object.path("properties");
        for (Map.Entry<String, JsonNode> property : stored.properties()) {
            if (returnProperties == null || returnProperties.contains(property.getKey())) {
                putValue(properties, property.getKey(), property.getValue(), types.get(property.getKey()));
            }
        }
        return new WeaviateObject(object.path("id").asString(), properties, vectors(object.path("vectors").get(Vectors.DEFAULT_NAME)), longOrNull(object.get("creationTimeUnix")),
                longOrNull(object.get("lastUpdateTimeUnix")), null);
    }

    private WeaviateObject fromGraphQl(JsonNode row, List<String> selected) {
        Map<String, String> types = client.propertyTypes(name);
        Map<String, Object> properties = new LinkedHashMap<>();
        for (String property : selected) {
            putValue(properties, property, row.get(property), types.get(property));
        }
        JsonNode additional = row.path("_additional");
        JsonNode score = additional.get("score");
        return new WeaviateObject(additional.path("id").asString(), properties, vectors(additional.path("vectors").get(Vectors.DEFAULT_NAME)),
                longOrNull(additional.get("creationTimeUnix")), longOrNull(additional.get("lastUpdateTimeUnix")),
                score == null || score.isNull() ? null : Float.valueOf(score.asString()));
    }

    private static void putValue(Map<String, Object> properties, String property, @Nullable JsonNode value, @Nullable String dataType) {
        Object converted = value == null ? null : convert(value, dataType == null ? "" : dataType);
        if (converted != null) {
            properties.put(property, converted);
        }
    }

    private static @Nullable Object convert(JsonNode value, String dataType) {
        if (value.isNull() || value.isMissingNode()) {
            return null;
        }
        if (value.isArray()) {
            String elementType = dataType.endsWith("[]") ? dataType.substring(0, dataType.length() - 2) : dataType;
            List<Object> list = new ArrayList<>(value.size());
            for (JsonNode element : value) {
                list.add(convert(element, elementType));
            }
            return list;
        }
        return switch (dataType) {
            case "int" -> value.isNumber() ? Long.valueOf(value.longValue()) : value.asString();
            case "number" -> value.isNumber() ? Double.valueOf(value.doubleValue()) : value.asString();
            case "boolean" -> value.isBoolean() ? Boolean.valueOf(value.booleanValue()) : value.asString();
            case "date" -> date(value.asString());
            default -> {
                if (value.isString()) {
                    yield value.asString();
                }
                if (value.isBoolean()) {
                    yield value.booleanValue();
                }
                if (value.isIntegralNumber()) {
                    yield value.longValue();
                }
                if (value.isNumber()) {
                    yield value.doubleValue();
                }
                yield value.toString();
            }
        };
    }

    private static Object date(String text) {
        try {
            return OffsetDateTime.parse(text);
        }
        catch (DateTimeParseException exception) {
            return text;
        }
    }

    private static @Nullable Long longOrNull(@Nullable JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        // REST returns the times as numbers, GraphQL as text
        return node.isNumber() ? node.longValue() : Long.valueOf(node.asString());
    }

    private static @Nullable Vectors vectors(@Nullable JsonNode node) {
        if (node == null || !node.isArray() || node.isEmpty() || !node.get(0).isArray()) {
            return null;
        }
        float[][] vectors = new float[node.size()][];
        for (int i = 0; i < vectors.length; i++) {
            JsonNode vector = node.get(i);
            vectors[i] = new float[vector.size()];
            for (int k = 0; k < vectors[i].length; k++) {
                vectors[i][k] = vector.get(k).floatValue();
            }
        }
        return new Vectors(vectors);
    }

    // ---------------------------------------------------------------- queries

    /**
     * Reads objects.
     */
    public final class Query {

        private Query() {
        }

        /**
         * Reads objects without a search, in the order of {@link QueryOptions#sortAscending} if it is set.
         *
         * @param options sets what the query returns and how it selects
         * @return the matching objects
         */
        public List<WeaviateObject> fetchObjects(UnaryOperator<QueryOptions> options) {
            return get(options.apply(new QueryOptions()), null, null);
        }

        /**
         * Keyword search (BM25).
         *
         * @param searchText the search text, sent as a GraphQL variable
         * @param options    sets what the query returns and how it selects
         * @return the matching objects, at most {@link QueryOptions#limit} of them
         */
        public List<WeaviateObject> bm25(String searchText, UnaryOperator<QueryOptions> options) {
            QueryOptions query = options.apply(new QueryOptions());
            StringBuilder search = new StringBuilder("bm25:{query:$q");
            appendQueryProperties(search, query);
            return get(query, search.append('}').toString(), searchText);
        }

        /**
         * Hybrid search: keyword search and vector search, fused by their relative scores. The options have to carry the
         * vector of the search text ({@link QueryOptions#nearVector}).
         *
         * @param searchText the search text, sent as a GraphQL variable
         * @param options    sets what the query returns and how it selects
         * @return the matching objects, at most {@link QueryOptions#limit} of them
         */
        public List<WeaviateObject> hybrid(String searchText, UnaryOperator<QueryOptions> options) {
            QueryOptions query = options.apply(new QueryOptions());
            if (query.nearVector == null || query.alpha == null) {
                throw new IllegalArgumentException("A hybrid search needs the vector of the search text");
            }
            StringBuilder search = new StringBuilder("hybrid:{query:$q,alpha:").append(query.alpha).append(",fusionType:relativeScoreFusion");
            appendQueryProperties(search, query);
            // The vector of a multi-vector index is a list of vectors; the plain "vector" field of hybrid only takes one vector.
            search.append(",targetVectors:[\"").append(Vectors.DEFAULT_NAME).append("\"],searches:{nearVector:{vector:[");
            GraphQl.value(search, query.nearVector);
            search.append("]}}}");
            return get(query, search.toString(), searchText);
        }

        /**
         * Reads one object through the REST API, with all of its properties.
         *
         * @param uuid the id of the object
         * @return the object, or empty if it does not exist
         */
        public Optional<WeaviateObject> fetchObjectById(String uuid) {
            return fetchObjectById(uuid, options -> options);
        }

        /**
         * Reads one object through the REST API. Of the options, the returned properties and the vector are used.
         *
         * @param uuid    the id of the object
         * @param options sets the returned properties and whether the vectors are returned
         * @return the object, or empty if it does not exist
         */
        public Optional<WeaviateObject> fetchObjectById(String uuid, UnaryOperator<QueryOptions> options) {
            QueryOptions query = options.apply(new QueryOptions());
            try {
                WeaviateTransport.Response response = client.transport().exchange(HttpMethod.GET, objectPath(uuid) + (query.includeVector ? "?include=vector" : ""), null);
                if (response.status() == 404) {
                    return Optional.empty();
                }
                JsonNode body = response.body();
                if (!response.isSuccess() || body == null) {
                    throw new WeaviateApiException(response.status(), body == null ? "no object" : body.toString());
                }
                return Optional.of(fromRest(body, query.returnProperties));
            }
            catch (IOException exception) {
                throw new WeaviateApiException(exception.getMessage(), exception);
            }
        }

        private void appendQueryProperties(StringBuilder search, QueryOptions query) {
            if (query.queryProperties != null) {
                search.append(",properties:");
                GraphQl.value(search, query.queryProperties);
            }
        }

        private List<WeaviateObject> get(QueryOptions query, @Nullable String search, @Nullable String searchText) {
            try {
                return runGet(query, search, searchText);
            }
            catch (WeaviateApiException exception) {
                if (exception.getMessage() == null || !exception.getMessage().contains("Cannot query field")) {
                    throw exception;
                }
                // another node added a property after this one read the schema
                client.forgetPropertyTypes(name);
                return runGet(query, search, searchText);
            }
        }

        private List<WeaviateObject> runGet(QueryOptions query, @Nullable String search, @Nullable String searchText) {
            List<String> selected = query.returnProperties != null ? query.returnProperties : scalarProperties();
            StringBuilder text = new StringBuilder(256);
            text.append(searchText != null ? "query($q:String!){Get{" : "{Get{").append(name);
            List<String> arguments = new ArrayList<>();
            if (query.limit != null) {
                arguments.add("limit:" + query.limit);
            }
            if (search != null) {
                arguments.add(search);
            }
            if (query.filter != null) {
                StringBuilder where = new StringBuilder("where:");
                GraphQl.value(where, query.filter.toWhere());
                arguments.add(where.toString());
            }
            if (query.sortAscendingBy != null) {
                arguments.add("sort:[{path:[\"" + query.sortAscendingBy + "\"],order:asc}]");
            }
            if (!arguments.isEmpty()) {
                text.append('(').append(String.join(",", arguments)).append(')');
            }
            text.append('{');
            selected.forEach(property -> text.append(property).append(' '));
            text.append("_additional{id");
            if (search != null) {
                text.append(" score");
            }
            if (query.creationTime) {
                text.append(" creationTimeUnix");
            }
            if (query.lastUpdateTime) {
                text.append(" lastUpdateTimeUnix");
            }
            if (query.includeVector) {
                text.append(" vectors{").append(Vectors.DEFAULT_NAME).append('}');
            }
            text.append("}}}}");

            JsonNode rows = client.transport().graphQl(text.toString(), searchText != null ? Map.of("q", searchText) : Map.of()).path("Get").path(name);
            List<WeaviateObject> objects = new ArrayList<>(rows.size());
            for (JsonNode row : rows) {
                objects.add(fromGraphQl(row, selected));
            }
            return objects;
        }

        private List<String> scalarProperties() {
            List<String> properties = new ArrayList<>();
            client.propertyTypes(name).forEach((property, dataType) -> {
                String elementType = dataType.endsWith("[]") ? dataType.substring(0, dataType.length() - 2) : dataType;
                if (SCALAR_TYPES.contains(elementType)) {
                    properties.add(property);
                }
            });
            return properties;
        }
    }

    // ---------------------------------------------------------------- writes

    /**
     * Writes and deletes objects through the REST API.
     */
    public final class Data {

        private Data() {
        }

        /**
         * @param uuid the id of an object
         * @return whether the object exists
         * @throws IOException if no response arrived
         */
        public boolean exists(String uuid) throws IOException {
            WeaviateTransport.Response response = client.transport().exchange(HttpMethod.HEAD, objectPath(uuid), null);
            if (response.status() == 404) {
                return false;
            }
            if (!response.isSuccess()) {
                throw new WeaviateApiException(response.status(), "Could not check whether object " + uuid + " exists");
            }
            return true;
        }

        /**
         * Creates an object.
         *
         * @param uuid       the id of the new object
         * @param properties its properties
         * @param vectors    its chunk vectors, or null for an object without vectors
         * @throws IOException          if no response arrived
         * @throws WeaviateApiException if Weaviate refuses; the message contains "already exists" if the id is taken
         */
        public void insert(String uuid, Map<String, Object> properties, @Nullable Vectors vectors) throws IOException {
            client.transport().send(HttpMethod.POST, "/v1/objects", body(uuid, properties, vectors));
        }

        /**
         * Replaces all properties and vectors of an existing object.
         *
         * @param uuid       the id of the object
         * @param properties its new properties
         * @param vectors    its new chunk vectors, or null for an object without vectors
         * @throws IOException if no response arrived
         */
        public void replace(String uuid, Map<String, Object> properties, @Nullable Vectors vectors) throws IOException {
            client.transport().send(HttpMethod.PUT, objectPath(uuid), body(uuid, properties, vectors));
        }

        /**
         * @param uuid the id of the object to delete
         * @return whether the object existed
         * @throws IOException if no response arrived
         */
        public boolean deleteById(String uuid) throws IOException {
            WeaviateTransport.Response response = client.transport().exchange(HttpMethod.DELETE, objectPath(uuid), null);
            if (response.status() == 404) {
                return false;
            }
            if (!response.isSuccess()) {
                throw new WeaviateApiException(response.status(), response.body() == null ? "Could not delete object " + uuid : response.body().toString());
            }
            return true;
        }

        /**
         * Deletes the objects that match the filter, up to the batch limit of Weaviate; a caller repeats the call until
         * nothing matches any more.
         *
         * @param filter the objects to delete
         * @return how many objects matched and how many were deleted in this batch
         */
        public DeleteManyResult deleteMany(Filter filter) {
            Map<String, Object> match = new LinkedHashMap<>();
            match.put("class", name);
            match.put("where", filter.toRestWhere());
            try {
                JsonNode body = client.transport().send(HttpMethod.DELETE, "/v1/batch/objects", Map.of("match", match, "output", "minimal"));
                JsonNode results = body == null ? null : body.get("results");
                if (results == null) {
                    throw new WeaviateApiException(200, "Batch delete without results");
                }
                return new DeleteManyResult(results.path("matches").asLong(), results.path("successful").asLong(), results.path("failed").asLong());
            }
            catch (IOException exception) {
                throw new WeaviateApiException(exception.getMessage(), exception);
            }
        }

        private Map<String, Object> body(String uuid, Map<String, Object> properties, @Nullable Vectors vectors) {
            properties.keySet().forEach(GraphQl::name);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("class", name);
            body.put("id", UUID.fromString(uuid).toString());
            body.put("properties", properties);
            if (vectors != null && vectors.multi() != null) {
                body.put("vectors", Map.of(Vectors.DEFAULT_NAME, vectors.multi()));
            }
            return body;
        }

    }

    /**
     * The outcome of one batch delete.
     *
     * @param matches    the number of objects that matched the filter in this batch
     * @param successful the number of deleted objects
     * @param failed     the number of objects that could not be deleted
     */
    public record DeleteManyResult(long matches, long successful, long failed) {
    }

    // ---------------------------------------------------------------- counting

    /**
     * Counts objects.
     */
    public final class Aggregate {

        private Aggregate() {
        }

        /**
         * @return the number of objects in the collection
         */
        public long totalCount() {
            JsonNode rows = client.transport().graphQl("{Aggregate{" + name + "{meta{count}}}}", Map.of()).path("Aggregate").path(name);
            return rows.path(0).path("meta").path("count").asLong();
        }

        /**
         * Returns the distinct values of a property among the objects that match the filter.
         *
         * @param filter   the objects to look at
         * @param property the property to group by
         * @param limit    the largest number of values to return
         * @return the values: a {@link Long} for an {@code int} property, a {@link Double} for a {@code number} property and a {@link String} otherwise
         */
        public List<Object> distinctValues(Filter filter, String property, int limit) {
            StringBuilder text = new StringBuilder("{Aggregate{").append(name).append("(where:");
            GraphQl.value(text, filter.toWhere());
            text.append(",groupBy:[\"").append(GraphQl.name(property)).append("\"],limit:").append(limit).append("){groupedBy{value}}}}");
            JsonNode rows = client.transport().graphQl(text.toString(), Map.of()).path("Aggregate").path(name);
            String dataType = client.propertyTypes(name).getOrDefault(property, "");
            List<Object> values = new ArrayList<>(rows.size());
            for (JsonNode row : rows) {
                JsonNode value = row.path("groupedBy").path("value");
                if (value.isNull() || value.isMissingNode()) {
                    continue;
                }
                // every group value arrives as text, a number in floating point notation
                String raw = value.asString();
                values.add(switch (dataType) {
                    case "int" -> (Object) new BigDecimal(raw).longValueExact();
                    case "number" -> Double.valueOf(raw);
                    default -> raw;
                });
            }
            return values;
        }
    }

    // ---------------------------------------------------------------- schema of the collection

    /**
     * Changes the schema of the collection.
     */
    public final class Config {

        private Config() {
        }

        public void addProperty(Property property) throws IOException {
            client.transport().send(HttpMethod.POST, "/v1/schema/" + name + "/properties", property.toJson());
            client.forgetPropertyTypes(name);
        }
    }
}
