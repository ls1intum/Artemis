package de.tum.cit.aet.artemis.globalsearch.service.weaviateclient;

import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * One object of a collection, as a query returned it.
 *
 * @param uuid          the id of the object
 * @param properties    the returned properties; a property without a value is absent
 * @param vectors       the vectors, if the query asked for them and the object has some
 * @param createdAt     the creation time in epoch milliseconds, if the query asked for it
 * @param lastUpdatedAt the time of the last write in epoch milliseconds, if the query asked for it
 * @param score         the search score, for a keyword or hybrid search
 */
public record WeaviateObject(String uuid, Map<String, Object> properties, @Nullable Vectors vectors, @Nullable Long createdAt, @Nullable Long lastUpdatedAt,
        @Nullable Float score) {
}
