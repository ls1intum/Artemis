package de.tum.cit.aet.artemis.iris.domain.message;

/** How a solution offer ended: one of its choices, or why it ended without one. */
public enum IrisSolutionOutcome {

    /** Solution offer: work on it with help. */
    TRY_MYSELF,
    /** Solution offer: see the complete solution. */
    SHOW_SOLUTION,
    /** Summary offer: summarize the solution in one's own words. */
    SUMMARIZE,
    /** Summary offer: decline. */
    SKIP_SUMMARY,
    /** A typed message that was about something else; it ended the offer and was answered as usual. */
    UNRELATED,
    /** A typed message whose meaning could not be read, for example because the classifier failed. */
    UNCLASSIFIED,
    /** The offer was closed unanswered by a switch of the context or the session. */
    CLOSED;

    /**
     * The outcome of a choice.
     *
     * @param choice a button of an offer
     * @return the outcome with the same name
     */
    public static IrisSolutionOutcome of(IrisSolutionChoice choice) {
        return valueOf(choice.name());
    }
}
