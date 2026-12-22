package de.tum.cit.aet.artemis.iris.domain.solutionstudy;

/** The group of the solution study a student is in for a study exercise, assigned when a tutor starts the exercise for them. */
public enum IrisSolutionGroup {
    /** Iris gives its reasoning for a solution request and lets the student choose the complete solution. */
    OFFER,
    /** Iris gives the same reasoning for a solution request but refuses; it offers nothing. */
    CONTROL
}
