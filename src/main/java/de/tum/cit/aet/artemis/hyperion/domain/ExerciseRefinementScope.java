package de.tum.cit.aet.artemis.hyperion.domain;

/** Allowed changes to the draft. The server checks every file against this selection before showing a preview. */
public enum ExerciseRefinementScope {
    STATEMENT, TESTS, EXERCISE
}
