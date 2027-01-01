package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;

/**
 * One unfinished assessment together with the submission it locks, as the assessment-locks pages of a course and an exam need it.
 * A submission with several unfinished assessments has one row per assessment.
 *
 * @param submissionId    the id of the locked submission
 * @param submissionDate  when the submission was made
 * @param participationId the id of the participation the submission belongs to
 * @param submissionCount the number of submissions of that participation
 * @param exerciseId      the id of the exercise
 * @param exerciseType    the type of the exercise, which is also the type of every submission of it
 * @param exerciseTitle   the title of the exercise
 * @param exerciseGroupId the id of the exercise group, for exam exercises only
 * @param resultId        the id of the unfinished assessment
 * @param score           the score saved so far
 * @param completionDate  the completion date, which is missing while the submission is locked
 * @param correctionRound the correction round of the assessment
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LockedSubmissionRowDTO(long submissionId, @Nullable ZonedDateTime submissionDate, long participationId, long submissionCount, long exerciseId,
        ExerciseType exerciseType, String exerciseTitle, @Nullable Long exerciseGroupId, long resultId, @Nullable Double score, @Nullable ZonedDateTime completionDate,
        @Nullable Integer correctionRound) {

    /** Used by the queries, which select the entity class of the exercise. */
    public LockedSubmissionRowDTO(long submissionId, @Nullable ZonedDateTime submissionDate, long participationId, long submissionCount, long exerciseId,
            Class<? extends Exercise> exerciseClass, String exerciseTitle, @Nullable Long exerciseGroupId, long resultId, @Nullable Double score,
            @Nullable ZonedDateTime completionDate, @Nullable Integer correctionRound) {
        this(submissionId, submissionDate, participationId, submissionCount, exerciseId, ExerciseType.getExerciseTypeFromClass(exerciseClass), exerciseTitle, exerciseGroupId,
                resultId, score, completionDate, correctionRound);
    }
}
