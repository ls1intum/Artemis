package de.tum.cit.aet.artemis.sandbox.domain;

/**
 * Why a blocked access is not permitted.
 */
public enum FindingVerdict {
    /** A security policy could permit the access, but the test is meant to have it blocked or the code should not make it. */
    SHOULD_NOT_BE_ALLOWED,
    /** No security policy can permit the access, e.g. reflection, so the code or the test has to change. */
    CANNOT_BE_ALLOWED
}
