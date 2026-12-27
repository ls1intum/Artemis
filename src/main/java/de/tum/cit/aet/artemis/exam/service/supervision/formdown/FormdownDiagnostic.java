package de.tum.cit.aet.artemis.exam.service.supervision.formdown;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * One problem found while parsing a Formdown step source.
 *
 * @param code    the kind of problem
 * @param line    the 1-based source line
 * @param column  the 1-based code-point column of the start of the offending field or construct
 * @param field   the field name when it is already known
 * @param message a developer-facing explanation, never part of the conformance contract
 */
public record FormdownDiagnostic(Code code, int line, int column, @Nullable String field, String message) {

    /**
     * The diagnostic codes of the Formdown Artemis profile.
     * <p>
     * The wire names are part of the shared conformance contract and must not drift.
     */
    public enum Code {

        INVALID_FIELD("invalid-field"), INVALID_FIELD_NAME("invalid-field-name"), DUPLICATE_FIELD("duplicate-field"), MISSING_LABEL("missing-label"),
        UNSUPPORTED_FIELD_TYPE("unsupported-field-type"), INVALID_ATTRIBUTE("invalid-attribute"), MISSING_OPTIONS("missing-options"), INVALID_OPTION("invalid-option"),
        LIMIT_EXCEEDED("limit-exceeded"), UNSUPPORTED_FEATURE("unsupported-feature"), INVALID_VALUE("invalid-value");

        private final String wireName;

        Code(String wireName) {
            this.wireName = wireName;
        }

        /**
         * @return the wire name used in the shared conformance file
         */
        @JsonValue
        public String wireName() {
            return wireName;
        }
    }
}
