package de.tum.cit.aet.artemis.iris.domain.message;

/** The group of the solution study a run belongs to, set by the feature toggles while the solution workflow is enabled. */
public enum IrisSolutionGroup {
    /** Iris gives its reasoning for a solution request and lets the student choose the complete solution. */
    OFFER,
    /** Iris gives the same reasoning for a solution request but refuses; it offers nothing. */
    CONTROL
}
