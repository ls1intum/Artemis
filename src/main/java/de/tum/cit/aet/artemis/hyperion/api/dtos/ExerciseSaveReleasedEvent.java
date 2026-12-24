package de.tum.cit.aet.artemis.hyperion.api.dtos;

/**
 * Published on the releasing node once a writer, e.g. a save or an external mutation such as a timeline update, released the live-save boundary of an
 * exercise. Build results that arrived while it held the boundary skipped the discovery of their test cases and can be discovered now.
 *
 * @param exerciseId the exercise whose boundary was released
 */
public record ExerciseSaveReleasedEvent(long exerciseId) {
}
