package de.tum.cit.aet.artemis.sandbox.domain;

/**
 * How far a policy suggestion is.
 */
public enum PolicySuggestionState {

    /** The exercise is being read. */
    COLLECTING,
    /** The language model is asked. */
    ASKING_MODEL,
    /** The answer of the model is checked and the change of the policies is built. */
    CHECKING,
    /** The suggestion is ready. */
    SUCCEEDED,
    /** No suggestion could be made, see {@link PolicySuggestionFailure}. */
    FAILED;

    /**
     * @return whether the suggestion is still being made
     */
    public boolean isRunning() {
        return this != SUCCEEDED && this != FAILED;
    }
}
