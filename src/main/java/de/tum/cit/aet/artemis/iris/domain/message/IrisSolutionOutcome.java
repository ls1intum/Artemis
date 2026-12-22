package de.tum.cit.aet.artemis.iris.domain.message;

/** How a solution offer ended: one of its choices, or why it ended without one. */
public enum IrisSolutionOutcome {

    TRY_MYSELF, SHOW_SOLUTION, SUMMARIZE, SKIP_SUMMARY,
    /** A typed message that was about something else; it ended the offer and was answered as usual. */
    UNRELATED,
    /** A typed message whose meaning could not be read, for example because the classifier failed. */
    UNCLASSIFIED,
    /** The offer was closed unanswered by a switch of the context or the session. */
    CLOSED;

    public static IrisSolutionOutcome of(IrisSolutionChoice choice) {
        return valueOf(choice.name());
    }
}
