package de.tum.cit.aet.artemis.globalsearch.service.weaviateclient;

import java.util.Arrays;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * What a query returns and how it selects: every setter returns the options, so that a query is written as one chain.
 */
public final class QueryOptions {

    @Nullable
    Integer limit;

    @Nullable
    Filter filter;

    @Nullable
    List<String> returnProperties;

    boolean creationTime;

    boolean lastUpdateTime;

    boolean includeVector;

    @Nullable
    String sortAscendingBy;

    @Nullable
    List<String> queryProperties;

    float @Nullable [] nearVector;

    @Nullable
    Float alpha;

    QueryOptions() {
    }

    public QueryOptions limit(int newLimit) {
        this.limit = newLimit;
        return this;
    }

    public QueryOptions filters(@Nullable Filter newFilter) {
        this.filter = newFilter;
        return this;
    }

    /**
     * @param properties the properties to return; without this call a query returns all of them
     * @return these options
     */
    public QueryOptions returnProperties(String... properties) {
        return returnProperties(Arrays.asList(properties));
    }

    public QueryOptions returnProperties(List<String> properties) {
        properties.forEach(GraphQl::name);
        this.returnProperties = List.copyOf(properties);
        return this;
    }

    public QueryOptions returnCreationTime() {
        this.creationTime = true;
        return this;
    }

    public QueryOptions returnLastUpdateTime() {
        this.lastUpdateTime = true;
        return this;
    }

    public QueryOptions includeVector() {
        this.includeVector = true;
        return this;
    }

    public QueryOptions sortAscending(String property) {
        this.sortAscendingBy = GraphQl.name(property);
        return this;
    }

    /**
     * @param properties the properties a keyword search looks at, each with an optional weight as in {@code title^3}; without this call it looks at all searchable ones
     * @return these options
     */
    public QueryOptions queryProperties(String... properties) {
        List<String> names = Arrays.asList(properties);
        names.forEach(GraphQl::boostedName);
        this.queryProperties = List.copyOf(names);
        return this;
    }

    /**
     * Sets the vector side of a hybrid search.
     *
     * @param queryVector the vector of the search text
     * @param newAlpha    the weight of the vector side, between 0 (keyword only) and 1 (vector only)
     * @return these options
     */
    public QueryOptions nearVector(float[] queryVector, float newAlpha) {
        this.nearVector = queryVector;
        this.alpha = newAlpha;
        return this;
    }
}
