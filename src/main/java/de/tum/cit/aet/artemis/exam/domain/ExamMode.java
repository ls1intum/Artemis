package de.tum.cit.aet.artemis.exam.domain;

/**
 * The kind of an exam.
 * <p>
 * The practice modes were called {@code TEST} and {@code TEST_WITH_SUPERVISED_SESSION} before Artemis 10.9. The database rows were renamed by a Liquibase changelog,
 * and the REST API accepts only the new names.
 */
public enum ExamMode {

    REAL, PRACTICE, PRACTICE_WITH_SUPERVISED_SESSION;

    public boolean isReal() {
        return this == REAL;
    }
}
