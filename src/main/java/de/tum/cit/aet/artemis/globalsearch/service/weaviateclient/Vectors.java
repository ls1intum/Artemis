package de.tum.cit.aet.artemis.globalsearch.service.weaviateclient;

import org.jspecify.annotations.Nullable;

/**
 * The vectors of one object under the vector name {@link #DEFAULT_NAME}: one vector per chunk for a multi-vector index.
 *
 * @param multi the chunk vectors, or null if the object has a single vector or none
 */
public record Vectors(float @Nullable [][] multi) {

    /** The name Weaviate gives the vector of a collection that declares one vector without naming it. */
    public static final String DEFAULT_NAME = "default";

    public static Vectors of(float[][] vectors) {
        return new Vectors(vectors);
    }

    /**
     * @return the chunk vectors of a multi-vector index, or null
     */
    public float @Nullable [][] getDefaultMulti() {
        return multi;
    }
}
