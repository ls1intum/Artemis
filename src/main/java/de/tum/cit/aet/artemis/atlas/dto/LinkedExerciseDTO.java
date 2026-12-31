package de.tum.cit.aet.artemis.atlas.dto;

import java.time.ZonedDateTime;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;

/**
 * Database projection of an exercise that is linked to a competency. The categories are loaded separately to avoid repeating the row once per category.
 *
 * @param type         the entity class produced by Hibernate's {@code TYPE(...)} function
 * @param examExercise whether the exercise belongs to an exam, which hides it from students
 * @param courseId     the course of the exercise, also for an exam exercise
 * @param onlineCourse whether students of the course only see the exercises that they launched through LTI
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LinkedExerciseDTO(double weight, boolean generatedByAi, long id, String title, @Nullable String shortName, Class<?> type, @Nullable ZonedDateTime releaseDate,
        @Nullable ZonedDateTime startDate, @Nullable ZonedDateTime dueDate, @Nullable ZonedDateTime assessmentDueDate, @Nullable Double maxPoints, @Nullable Double bonusPoints,
        @Nullable AssessmentType assessmentType, @Nullable DifficultyLevel difficulty, @Nullable IncludedInOverallScore includedInOverallScore, @Nullable ExerciseMode mode,
        @Nullable Boolean allowOnlineEditor, @Nullable Boolean allowOfflineIde, boolean examExercise, long courseId, @Nullable Boolean onlineCourse) {

    /** Follows {@link Exercise#isVisibleToStudents()}. */
    public boolean isVisibleToStudents() {
        return !examExercise && (releaseDate == null || releaseDate.isBefore(ZonedDateTime.now()));
    }

    public boolean isTeamMode() {
        return mode == ExerciseMode.TEAM;
    }

    /**
     * @param categories     the categories of the exercise
     * @param assignedTeamId the team of the requesting user in this exercise
     * @return the link in the form in which the client receives it
     */
    public CompetencyExerciseLinkResponseDTO toResponse(Set<String> categories, @Nullable Long assignedTeamId) {
        ExerciseType exerciseType = ExerciseType.getExerciseTypeFromClass(type);
        boolean isQuiz = exerciseType == ExerciseType.QUIZ;
        Boolean quizStarted = isQuiz ? isVisibleToStudents() : null;
        Boolean quizEnded = isQuiz ? dueDate != null && ZonedDateTime.now().isAfter(dueDate) : null;
        return new CompetencyExerciseLinkResponseDTO(weight, generatedByAi,
                new ExerciseForCompetencyDTO(id, title, shortName, exerciseType, releaseDate, startDate, dueDate, assessmentDueDate, maxPoints, bonusPoints, assessmentType,
                        difficulty, includedInOverallScore, mode, categories, isTeamMode(), assignedTeamId, isTeamMode(), allowOnlineEditor, allowOfflineIde, quizStarted,
                        quizEnded));
    }
}
