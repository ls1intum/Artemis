package de.tum.cit.aet.artemis.atlas.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What a competency requires and how far one user has come.
 *
 * @param accuracyOfScores the number of decimal places to which the course rounds scores
 * @param progress         the progress of the user, or null if there is none yet
 * @param confidence       the confidence in this progress, or null if there is no progress yet
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CompetencyMasteryDTO(long competencyId, long courseId, int masteryThreshold, Integer accuracyOfScores, @Nullable Double progress, @Nullable Double confidence) {
}
