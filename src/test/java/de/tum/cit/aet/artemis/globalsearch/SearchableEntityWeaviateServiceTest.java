package de.tum.cit.aet.artemis.globalsearch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema;
import de.tum.cit.aet.artemis.globalsearch.exception.EmbeddingFailedException;
import de.tum.cit.aet.artemis.globalsearch.exception.WeaviateException;
import de.tum.cit.aet.artemis.globalsearch.repository.WeaviateOutboxRepository;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityContentHasher;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityResolver;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityVectorWriter;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;
import de.tum.cit.aet.artemis.globalsearch.service.WeaviateService;
import de.tum.cit.aet.artemis.globalsearch.service.embedding.SearchableEntityEmbeddingClient;
import de.tum.cit.aet.artemis.globalsearch.service.weaviateclient.Filter;
import de.tum.cit.aet.artemis.globalsearch.service.weaviateclient.WeaviateClientTestSupport;
import de.tum.cit.aet.artemis.globalsearch.service.weaviateclient.WeaviateClientTestSupport.GraphQlRequest;
import de.tum.cit.aet.artemis.globalsearch.service.weaviateclient.WeaviateClientTestSupport.StubbedCollection;

class SearchableEntityWeaviateServiceTest {

    private static final float[] QUERY_VECTOR = { 0.6f, 0.8f };

    private static final Map<String, String> PROPERTY_TYPES = Map.of(SearchableEntitySchema.Properties.ENTITY_ID, "int", SearchableEntitySchema.Properties.TITLE, "text",
            SearchableEntitySchema.Properties.RELEASE_DATE, "date");

    private static SearchableEntityWeaviateService createService(WeaviateService weaviateService, SearchableEntityEmbeddingClient embeddingClient) {
        return new SearchableEntityWeaviateService(weaviateService, mock(WeaviateOutboxRepository.class), mock(SearchableEntityResolver.class), JsonObjectMapper.get(),
                new SearchableEntityContentHasher(JsonObjectMapper.get()), mock(ApplicationEventPublisher.class), mock(SearchableEntityVectorWriter.class), embeddingClient,
                Runnable::run);
    }

    private static SearchableEntityEmbeddingClient embeddingClient(boolean enabled) {
        var embeddingClient = mock(SearchableEntityEmbeddingClient.class);
        when(embeddingClient.isEnabled()).thenReturn(enabled);
        when(embeddingClient.embedQuery(any())).thenReturn(QUERY_VECTOR);
        return embeddingClient;
    }

    /**
     * The response of Weaviate with one row, as its GraphQL API returns it.
     */
    private static List<Map<String, Object>> responseWithOneRow() {
        return List.of(Map.of(SearchableEntitySchema.Properties.ENTITY_ID, 23L, SearchableEntitySchema.Properties.TITLE, "Semantic exercise",
                SearchableEntitySchema.Properties.RELEASE_DATE, "2026-10-03T12:30:00Z", "_additional", Map.of("id", "00000000-0000-0000-0000-000000000023")));
    }

    /**
     * Lets the service work on a real collection handle whose requests are answered by the given stub, so the requests the
     * service sends can be inspected.
     */
    private static List<GraphQlRequest> withCollection(WeaviateService weaviateService, Function<GraphQlRequest, List<Map<String, Object>>> rows, Runnable body) {
        StubbedCollection collection = WeaviateClientTestSupport.stubbedCollection(SearchableEntitySchema.COLLECTION_NAME, PROPERTY_TYPES, rows);
        when(weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME)).thenReturn(collection.handle());
        body.run();
        return collection.requests();
    }

    @Test
    void searchEntityCandidatesForAnswer_wrapsCollectionFailures() {
        var weaviateService = mock(WeaviateService.class);
        when(weaviateService.getCollection(SearchableEntitySchema.COLLECTION_NAME)).thenThrow(new IllegalStateException("unavailable"));
        var searchableEntityWeaviateService = createService(weaviateService, embeddingClient(true));

        assertThatThrownBy(() -> searchableEntityWeaviateService.searchEntityCandidatesForAnswer("question", null, 10)).isInstanceOf(WeaviateException.class)
                .hasMessageContaining("Failed to search entity candidates").hasCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void searchEntityCandidatesForAnswer_buildsHybridQueriesWithTheQueryVectorAndWithAndWithoutAccessFilter() {
        var weaviateService = mock(WeaviateService.class);
        var embeddingClient = embeddingClient(true);
        var service = createService(weaviateService, embeddingClient);
        Filter filter = Filter.property(SearchableEntitySchema.Properties.COURSE_ID).eq(42L);
        List<List<SearchableEntityWeaviateService.AnswerCandidate>> results = new ArrayList<>();

        var requests = withCollection(weaviateService, _ -> responseWithOneRow(), () -> {
            results.add(service.searchEntityCandidatesForAnswer("semantic question", filter, 7));
            results.add(service.searchEntityCandidatesForAnswer("fallback question", null, 3));
        });

        assertThat(results.getFirst()).singleElement().satisfies(candidate -> {
            assertThat(candidate.properties()).containsEntry(SearchableEntitySchema.Properties.ENTITY_ID, 23L).containsEntry(SearchableEntitySchema.Properties.RELEASE_DATE,
                    "2026-10-03T12:30:00.000Z");
            // The row carries no chunk hashes and no vectors, so no passage can be determined reliably.
            assertThat(candidate.passage()).isNull();
        });
        assertThat(results.get(1)).singleElement()
                .satisfies(candidate -> assertThat(candidate.properties()).containsEntry(SearchableEntitySchema.Properties.TITLE, "Semantic exercise"));
        assertThat(requests).hasSize(2);
        assertHybridQuery(requests.getFirst(), "semantic question", 7, filter);
        assertHybridQuery(requests.get(1), "fallback question", 3, null);
        verify(embeddingClient).embedQuery("semantic question");
        assertThat(requests).noneMatch(GraphQlRequest::isKeywordSearch);
    }

    @Test
    void searchSearchableEntities_usesKeywordSearchWhenArtemisComputesNoEmbeddings() {
        var weaviateService = mock(WeaviateService.class);
        var embeddingClient = embeddingClient(false);
        var service = createService(weaviateService, embeddingClient);
        List<Map<String, Object>> results = new ArrayList<>();

        var requests = withCollection(weaviateService, _ -> responseWithOneRow(), () -> results.addAll(service.searchSearchableEntities("flyweight", null, 5)));

        assertThat(results).singleElement().satisfies(row -> assertThat(row).containsEntry(SearchableEntitySchema.Properties.ENTITY_ID, 23L));
        assertThat(requests).hasSize(1);
        assertKeywordQuery(requests.getFirst(), "flyweight", 5);
        verify(embeddingClient, never()).embedQuery(any());
    }

    @Test
    void searchSearchableEntities_fallsBackToKeywordSearchWhenTheQueryCannotBeEmbedded() {
        var weaviateService = mock(WeaviateService.class);
        var embeddingClient = embeddingClient(true);
        when(embeddingClient.embedQuery(any())).thenThrow(new EmbeddingFailedException("timeout"));
        var service = createService(weaviateService, embeddingClient);
        List<Map<String, Object>> results = new ArrayList<>();

        var requests = withCollection(weaviateService, _ -> responseWithOneRow(), () -> results.addAll(service.searchSearchableEntities("flyweight", null, 5)));

        assertThat(results).hasSize(1);
        assertThat(requests).hasSize(1);
        assertKeywordQuery(requests.getFirst(), "flyweight", 5);
    }

    @Test
    void searchSearchableEntities_fallsBackToKeywordSearchWhenTheHybridSearchFails() {
        var weaviateService = mock(WeaviateService.class);
        var service = createService(weaviateService, embeddingClient(true));
        List<Map<String, Object>> results = new ArrayList<>();

        var requests = withCollection(weaviateService, request -> {
            if (request.isHybridSearch()) {
                throw new IllegalStateException("collection has no vector index");
            }
            return responseWithOneRow();
        }, () -> results.addAll(service.searchSearchableEntities("flyweight", null, 5)));

        assertThat(results).hasSize(1);
        assertThat(requests).hasSize(2);
        assertThat(requests.getFirst().isHybridSearch()).isTrue();
        assertKeywordQuery(requests.get(1), "flyweight", 5);
    }

    private static void assertKeywordQuery(GraphQlRequest request, String expectedText, int expectedLimit) {
        assertThat(request.isKeywordSearch()).isTrue();
        assertThat(request.isHybridSearch()).isFalse();
        // the search text travels as a variable, so it is never part of the query text
        assertThat(request.query()).contains("bm25:{query:$q");
        assertThat(request.variables()).containsEntry("q", expectedText);
        assertThat(request.query()).contains("(limit:" + expectedLimit + ",");
    }

    private static void assertHybridQuery(GraphQlRequest request, String expectedText, int expectedLimit, Filter expectedFilter) {
        assertThat(request.isHybridSearch()).isTrue();
        assertThat(request.variables()).containsEntry("q", expectedText);
        // Without an explicit alpha, Weaviate weighs the vector with 0 and the search is keyword-only.
        assertThat(request.query()).contains("hybrid:{query:$q,alpha:0.75,fusionType:relativeScoreFusion,");
        // Artemis provides the query vector; Weaviate must not try to vectorize the text itself.
        assertThat(request.query()).contains("searches:{nearVector:{vector:[[0.6,0.8]]}}");
        // no restriction of the properties the keyword side looks at
        assertThat(request.query()).doesNotContain("properties:");
        assertThat(request.query()).contains("(limit:" + expectedLimit + ",");
        if (expectedFilter == null) {
            assertThat(request.query()).doesNotContain("where:");
        }
        else {
            assertThat(request.query()).contains("," + WeaviateClientTestSupport.whereArgument(expectedFilter));
        }
    }
}
