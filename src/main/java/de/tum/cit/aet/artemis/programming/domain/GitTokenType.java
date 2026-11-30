package de.tum.cit.aet.artemis.programming.domain;

import java.util.Arrays;
import java.util.Optional;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * The kind of git token shown in the user-settings token overview, used to route a revoke request to the correct table.
 */
public enum GitTokenType {

    STUDENT("PARTICIPATION"), STAFF("REPOSITORY");

    private final String legacyApiValue;

    GitTokenType(String legacyApiValue) {
        this.legacyApiValue = legacyApiValue;
    }

    /**
     * Keeps the existing client contract stable until the client-side terminology is migrated separately.
     *
     * @return the value currently used by the REST API
     */
    @JsonValue
    public String getApiValue() {
        return legacyApiValue;
    }

    /**
     * Resolves the existing REST API value to the renamed server-side concept.
     *
     * @param apiValue the value supplied by the client
     * @return the corresponding git token type, or empty when the value is unknown
     */
    public static Optional<GitTokenType> fromApiValue(String apiValue) {
        return Arrays.stream(values()).filter(type -> type.legacyApiValue.equals(apiValue)).findFirst();
    }
}
