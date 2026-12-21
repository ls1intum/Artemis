package de.tum.cit.aet.artemis.iris.domain.message;

/** Result of the study's request classifier, including unavailable decisions. */
public enum IrisSolutionRequestStatus {
    DETECTED, NOT_DETECTED, FAILED, NOT_CONFIGURED, NOT_CHECKED
}
