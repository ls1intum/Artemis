package de.tum.cit.aet.artemis.sandbox.domain;

/**
 * The repository of a programming exercise whose build result a policy suggestion reads.
 */
public enum PolicySuggestionBuild {

    /** The template repository, which students start from. */
    TEMPLATE,
    /** The solution repository, which has to pass every test. */
    SOLUTION
}
