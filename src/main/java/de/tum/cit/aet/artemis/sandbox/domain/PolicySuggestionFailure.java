package de.tum.cit.aet.artemis.sandbox.domain;

/**
 * Why no policy suggestion could be made.
 */
public enum PolicySuggestionFailure {

    /** The language model could not be reached, took too long or answered with an error. */
    MODEL_FAILED,
    /** The answer of the model was refused by the checks, also after it was asked again with the problems. */
    INVALID_ANSWER,
    /** The suggestion stopped without a result, e.g. because the server node that made it was restarted. */
    INTERRUPTED,
    /** The exercise could not be read or another error occurred, which the server log names. */
    ERROR
}
