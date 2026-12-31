package de.tum.cit.aet.artemis.atlas.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;

/**
 * Database projection of an exercise in a learning path.
 *
 * @param weight       how much the exercise contributes to the competency
 * @param examExercise whether the exercise belongs to an exam, which hides it from students
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LearningPathExerciseRowDTO(long competencyId, double weight, long id, String title, @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime dueDate,
        boolean examExercise, Double maxPoints, @Nullable DifficultyLevel difficulty, IncludedInOverallScore includedInOverallScore, @Nullable AssessmentType assessmentType) {

    public boolean isVisibleToStudents() {
        return !examExercise && (releaseDate == null || releaseDate.isBefore(ZonedDateTime.now()));
    }
}
