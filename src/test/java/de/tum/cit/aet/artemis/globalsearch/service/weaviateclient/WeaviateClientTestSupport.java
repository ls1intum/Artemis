package de.tum.cit.aet.artemis.globalsearch.service.weaviateclient;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.springframework.test.util.ReflectionTestUtils;

import tools.jackson.databind.json.JsonMapper;

/**
 * Gives tests outside this package what only the package can reach: a collection handle whose GraphQL requests are
 * answered by the test instead of by Weaviate, the text a filter has in such a request, and the response timeout of the
 * client.
 */
public final class WeaviateClientTestSupport {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private WeaviateClientTestSupport() {
    }

    /**
     * One GraphQL request that a collection handle sent.
     *
     * @param query     the query text
     * @param variables the values of the variables of the query; a search passes its text as {@code q}
     */
    public record GraphQlRequest(String query, Map<String, Object> variables) {

        public boolean isHybridSearch() {
            return query.contains("hybrid:{");
        }

        public boolean isKeywordSearch() {
            return query.contains("bm25:{");
        }
    }

    /**
     * A real collection handle together with the GraphQL requests it sent.
     *
     * @param handle   the handle to hand to the code under test
     * @param requests the requests in the order they were sent, including the ones the test answered with an exception
     */
    public record StubbedCollection(CollectionHandle handle, List<GraphQlRequest> requests) {
    }

    /**
     * Creates a real collection handle on a client whose transport is a stub, so that the handle builds its requests as it
     * does against Weaviate, and the test sees their text.
     *
     * @param collectionName the stored name of the collection
     * @param propertyTypes  the data type of each property of the collection
     * @param rows           answers a {@code Get} request with the rows of the collection, each with its properties and its
     *                           {@code _additional} values; it may throw to let the request fail
     * @return the handle and the requests it sent
     */
    public static StubbedCollection stubbedCollection(String collectionName, Map<String, String> propertyTypes, Function<GraphQlRequest, List<Map<String, Object>>> rows) {
        List<GraphQlRequest> requests = new CopyOnWriteArrayList<>();
        WeaviateTransport transport = mock(WeaviateTransport.class);
        when(transport.graphQl(anyString(), anyMap())).thenAnswer(invocation -> {
            GraphQlRequest request = new GraphQlRequest(invocation.getArgument(0), invocation.getArgument(1));
            requests.add(request);
            return MAPPER.valueToTree(Map.of("Get", Map.of(collectionName, rows.apply(request))));
        });
        WeaviateClient client = mock(WeaviateClient.class);
        when(client.transport()).thenReturn(transport);
        when(client.propertyTypes(collectionName)).thenReturn(propertyTypes);
        return new StubbedCollection(new CollectionHandle(client, collectionName), requests);
    }

    /**
     * @param filter a filter
     * @return the argument with which a GraphQL request passes that filter
     */
    public static String whereArgument(Filter filter) {
        StringBuilder text = new StringBuilder("where:");
        GraphQl.value(text, filter.toWhere());
        return text.toString();
    }

    /**
     * @return how long the client waits for the response to one request
     */
    public static Duration readTimeout() {
        return (Duration) ReflectionTestUtils.getField(WeaviateTransport.class, "READ_TIMEOUT");
    }
}
