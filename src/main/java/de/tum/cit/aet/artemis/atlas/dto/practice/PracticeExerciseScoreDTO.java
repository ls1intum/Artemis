package de.tum.cit.aet.artemis.atlas.dto.practice;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The latest score of a student in an exercise linked to a competency, as practice question selection reads it.
 *
 * @param competencyId     the ID of the competency
 * @param exerciseId       the ID of the exercise
 * @param linkWeight       the weight of the link between the competency and the exercise
 * @param lastScore        the latest score in percent, which can exceed 100 with bonus points
 * @param lastModifiedDate when the score last changed
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PracticeExerciseScoreDTO(long competencyId, long exerciseId, double linkWeight, Double lastScore, Instant lastModifiedDate) {
}
