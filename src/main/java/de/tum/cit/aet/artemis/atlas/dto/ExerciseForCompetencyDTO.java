package de.tum.cit.aet.artemis.atlas.dto;

import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Set;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseForCompetencyDTO(long id, String title, String shortName, ExerciseType type, @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime startDate,
        @Nullable ZonedDateTime dueDate, @Nullable ZonedDateTime assessmentDueDate, @Nullable Double maxPoints, @Nullable Double bonusPoints,
        @Nullable AssessmentType assessmentType, @Nullable DifficultyLevel difficulty, @Nullable IncludedInOverallScore includedInOverallScore, @Nullable ExerciseMode mode,
        @Nullable Set<String> categories, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean teamMode, @Nullable Long studentAssignedTeamId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean studentAssignedTeamIdComputed, @Nullable Boolean allowOnlineEditor, @Nullable Boolean allowOfflineIde,
        @Nullable Boolean quizStarted, @Nullable Boolean quizEnded) {

    /**
     * Maps an exercise to a competency exercise DTO.
     *
     * @param exercise        the exercise to map
     * @param assignedTeamIds the teams of the requesting user by exercise
     * @return the DTO or null if the exercise is null
     */
    public static @Nullable ExerciseForCompetencyDTO of(@Nullable Exercise exercise, Map<Long, Long> assignedTeamIds) {
        if (exercise == null) {
            return null;
        }

        Boolean allowOnlineEditor = null;
        Boolean allowOfflineIde = null;
        if (exercise instanceof ProgrammingExercise programmingExercise) {
            allowOnlineEditor = programmingExercise.isAllowOnlineEditor();
            allowOfflineIde = programmingExercise.isAllowOfflineIde();
        }

        Boolean quizStarted = null;
        Boolean quizEnded = null;
        if (exercise instanceof QuizExercise quizExercise) {
            quizStarted = quizExercise.isQuizStarted();
            quizEnded = quizExercise.isQuizEnded();
        }

        Set<String> categories = Hibernate.isInitialized(exercise.getCategories()) ? exercise.getCategories() : Set.of();
        return new ExerciseForCompetencyDTO(exercise.getId(), exercise.getTitle(), exercise.getShortName(), exercise.getExerciseType(), exercise.getReleaseDate(),
                exercise.getStartDate(), exercise.getDueDate(), exercise.getAssessmentDueDate(), exercise.getMaxPoints(), exercise.getBonusPoints(), exercise.getAssessmentType(),
                exercise.getDifficulty(), exercise.getIncludedInOverallScore(), exercise.getMode(), categories, exercise.isTeamMode(), assignedTeamIds.get(exercise.getId()),
                exercise.isTeamMode(), allowOnlineEditor, allowOfflineIde, quizStarted, quizEnded);
    }
}
