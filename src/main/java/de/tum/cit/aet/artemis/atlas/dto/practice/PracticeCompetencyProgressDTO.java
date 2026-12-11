package de.tum.cit.aet.artemis.atlas.dto.practice;

import org.jspecify.annotations.Nullable;

/**
 * The progress of a student in a competency, as practice question selection reads it.
 *
 * @param competencyId the ID of the competency
 * @param progress     the progress, from 0 to 100
 * @param confidence   the confidence factor applied to the progress
 */
public record PracticeCompetencyProgressDTO(long competencyId, @Nullable Double progress, @Nullable Double confidence) {
}
