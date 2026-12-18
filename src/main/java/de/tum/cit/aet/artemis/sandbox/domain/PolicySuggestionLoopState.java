package de.tum.cit.aet.artemis.sandbox.domain;

/**
 * How far an automatic application of policy suggestions is.
 */
public enum PolicySuggestionLoopState {

    /** It suggests, saves or waits for the builds of a round. */
    RUNNING,
    /** It ended because nothing is left to allow, see {@link PolicySuggestionLoopOutcome}. */
    FINISHED,
    /** It ended before nothing was left to allow, e.g. at the round limit or because the instructor stopped it. */
    STOPPED,
    /** It ended because a suggestion, a save or the server failed. */
    FAILED;

    /**
     * @return whether it is still running
     */
    public boolean isRunning() {
        return this == RUNNING;
    }
}
