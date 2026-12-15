package de.tum.cit.aet.artemis.exam.domain;

import com.fasterxml.jackson.annotation.JsonAlias;

/**
 * The kind of an exam.
 * <p>
 * The practice modes were called {@code TEST} and {@code TEST_WITH_SUPERVISED_SESSION} before. The old names are still accepted when a value is read from a
 * request ({@link JsonAlias}), but the server only writes the new ones. The old names are deprecated and will be removed in a later release.
 */
public enum ExamMode {

    REAL,

    @JsonAlias("TEST")
    PRACTICE,

    @JsonAlias("TEST_WITH_SUPERVISED_SESSION")
    PRACTICE_WITH_SUPERVISED_SESSION;

    public boolean isReal() {
        return this == REAL;
    }
}
