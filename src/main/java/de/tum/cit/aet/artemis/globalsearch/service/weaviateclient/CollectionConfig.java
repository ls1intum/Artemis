package de.tum.cit.aet.artemis.globalsearch.service.weaviateclient;

import java.util.List;

/**
 * The configuration of a collection: what Artemis sets when it creates one, and what it reads back to decide whether an
 * existing collection still fits.
 *
 * @param properties   the properties
 * @param selfProvided whether every vector of the collection comes from the writer, and none from a vectorizer module of Weaviate
 * @param multiVector  whether an object carries several vectors (one per chunk) that a search scores by the best one
 * @param indexNulls   whether a filter can ask for a property without a value
 * @param referenceTo  references to other collections, as pairs of property name and target collection
 */
public record CollectionConfig(List<Property> properties, boolean selfProvided, boolean multiVector, boolean indexNulls, List<Reference> referenceTo) {

    /**
     * A reference from an object of this collection to objects of another one.
     *
     * @param name             the name of the reference property
     * @param targetCollection the collection the reference points to
     */
    public record Reference(String name, String targetCollection) {
    }

    public static CollectionConfig of(List<Property> properties, boolean multiVector, boolean indexNulls) {
        return new CollectionConfig(properties, true, multiVector, indexNulls, List.of());
    }

    public CollectionConfig withReferences(List<Reference> references) {
        return new CollectionConfig(properties, selfProvided, multiVector, indexNulls, references);
    }
}
