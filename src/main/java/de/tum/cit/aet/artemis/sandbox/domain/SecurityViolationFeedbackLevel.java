package de.tum.cit.aet.artemis.sandbox.domain;

/** How much a blocked action reveals to students, as the policy file names it in {@code theSecurityViolationFeedbackLevelIs}. */
public enum SecurityViolationFeedbackLevel {
    DEBUG,
    /** The level Ares uses if the policy names none. */
    HIGH, MEDIUM, LOW
}
