package de.tum.cit.aet.artemis.sandbox.domain;

/**
 * Why an automatic application of policy suggestions ended.
 */
public enum PolicySuggestionLoopOutcome {

    /** The latest builds show no access that Ares blocked, and the suggestion changes nothing. */
    NO_BLOCKED_ACCESS,
    /** The suggestion changes nothing although Ares still blocks accesses: the model holds that they should stay blocked or that no policy can allow them. */
    NOTHING_TO_ALLOW,
    /** Every round saved a change and the last suggestion still proposes one. */
    ROUND_LIMIT,
    /** The last suggestion warns about an access it allows, e.g. a shell, so the instructor reviews it in the dialog instead of having it saved. */
    REVIEW_NEEDED,
    /** The instructor stopped it. */
    STOPPED_BY_INSTRUCTOR,
    /** The tests repository changed elsewhere, so a suggestion no longer fits it. */
    REPOSITORY_CHANGED,
    /** The builds that a saved change started did not finish in time. */
    BUILDS_TIMED_OUT,
    /** A suggestion failed, see the failure of the last round. */
    SUGGESTION_FAILED,
    /** The change of a suggestion could not be saved. */
    SAVE_FAILED,
    /** It stopped reporting, e.g. because its node was restarted. */
    INTERRUPTED,
    /** An unexpected error ended it. */
    ERROR
}
