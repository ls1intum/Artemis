package de.tum.cit.aet.artemis.atlas.dto;

import java.time.Instant;
import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Database projection of a competency in the learning path of one user, without its learning objects.
 *
 * @param prerequisite         whether the competency is a prerequisite of the course
 * @param accuracyOfScores     the number of decimal places to which the course rounds scores
 * @param progress             the progress of the user, or null if there is none yet
 * @param progressModifiedDate when the progress of the user last changed
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LearningPathCompetencyRowDTO(long id, String title, @Nullable ZonedDateTime softDueDate, boolean prerequisite, long courseId, int masteryThreshold,
        Integer accuracyOfScores, @Nullable Double progress, @Nullable Double confidence, @Nullable Instant progressModifiedDate) {
}
