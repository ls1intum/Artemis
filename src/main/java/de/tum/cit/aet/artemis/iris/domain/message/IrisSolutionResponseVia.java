package de.tum.cit.aet.artemis.iris.domain.message;

/** How a solution offer was answered or ended. */
public enum IrisSolutionResponseVia {
    /** The student clicked one of its buttons. */
    CLICK,
    /** The student typed a message right after it. */
    TEXT,
    /** The student left the session while it was open. */
    SESSION_SWITCH,
    /** Data collection for the exercise ended. */
    STUDY_END
}
