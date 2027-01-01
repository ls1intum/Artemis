package de.tum.cit.aet.artemis.atlas.dto;

import java.time.ZonedDateTime;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseForCompetencyDTO(long id, String title, String shortName, ExerciseType type, @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime startDate,
        @Nullable ZonedDateTime dueDate, @Nullable ZonedDateTime assessmentDueDate, @Nullable Double maxPoints, @Nullable Double bonusPoints,
        @Nullable AssessmentType assessmentType, @Nullable DifficultyLevel difficulty, @Nullable IncludedInOverallScore includedInOverallScore, @Nullable ExerciseMode mode,
        @Nullable Set<String> categories, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean teamMode, @Nullable Long studentAssignedTeamId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean studentAssignedTeamIdComputed, @Nullable Boolean allowOnlineEditor, @Nullable Boolean allowOfflineIde,
        @Nullable Boolean quizStarted, @Nullable Boolean quizEnded) {
}
