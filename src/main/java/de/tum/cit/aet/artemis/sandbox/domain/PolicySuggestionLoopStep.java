package de.tum.cit.aet.artemis.sandbox.domain;

/**
 * What a running automatic application of policy suggestions does in its current round.
 */
public enum PolicySuggestionLoopStep {

    /** A suggestion is made for the head commit of the tests repository. */
    SUGGESTING,
    /** The change of the suggestion is saved in one commit of the tests repository. */
    SAVING,
    /** The template and solution builds that the saved commit started are awaited. */
    WAITING_FOR_BUILDS
}
