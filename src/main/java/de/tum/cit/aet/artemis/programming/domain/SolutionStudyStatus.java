package de.tum.cit.aet.artemis.programming.domain;

/** Only study exercises have a status: ACTIVE while the study runs, ENDED afterwards, also once its data is deleted. Every other exercise has none. */
public enum SolutionStudyStatus {
    ACTIVE, ENDED
}
