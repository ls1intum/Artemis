package de.tum.cit.aet.artemis.atlas.dto.practice;

import java.time.Instant;
import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The latest score of a student in an exercise linked to a competency, as practice question selection reads it.
 *
 * @param competencyId the ID of the competency
 * @param exerciseId   the ID of the exercise
 * @param linkWeight   the weight of the link between the competency and the exercise
 * @param lastScore    the latest score in percent, which can exceed 100 with bonus points
 * @param scoreDate    when the student received the latest score: the completion date of its result, or when the score last changed if it has no result
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PracticeExerciseScoreDTO(long competencyId, long exerciseId, double linkWeight, Double lastScore, Instant scoreDate) {

    /**
     * Creates the entry from a query. The completion date of the result is preferred, because the modification date of the score also changes
     * when the score is only recalculated, for example after the maximum points of the exercise changed.
     *
     * @param competencyId             the ID of the competency
     * @param exerciseId               the ID of the exercise
     * @param linkWeight               the weight of the link between the competency and the exercise
     * @param lastScore                the latest score in percent
     * @param lastResultCompletionDate the completion date of the result of the latest score, or {@code null} if it has none
     * @param lastModifiedDate         when the score last changed
     */
    public PracticeExerciseScoreDTO(long competencyId, long exerciseId, double linkWeight, Double lastScore, @Nullable ZonedDateTime lastResultCompletionDate,
            Instant lastModifiedDate) {
        this(competencyId, exerciseId, linkWeight, lastScore, lastResultCompletionDate != null ? lastResultCompletionDate.toInstant() : lastModifiedDate);
    }
}
