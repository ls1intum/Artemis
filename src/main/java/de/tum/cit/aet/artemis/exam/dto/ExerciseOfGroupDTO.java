package de.tum.cit.aet.artemis.exam.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;

/** The summary of an exercise together with the id of its exercise group. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseOfGroupDTO(long groupId, ExerciseForExerciseGroupDTO exercise) {

    /** Builds the summary from the columns of a JPQL query. It must return the same values as {@link ExerciseForExerciseGroupDTO#of}. */
    public ExerciseOfGroupDTO(long groupId, long exerciseId, Class<? extends Exercise> exerciseClass, @Nullable String title, @Nullable Double maxPoints,
            @Nullable Double bonusPoints, @Nullable IncludedInOverallScore includedInOverallScore, @Nullable AssessmentType assessmentType, @Nullable ExerciseMode mode,
            @Nullable String shortName, @Nullable String projectKey, @Nullable Boolean allowOfflineIde, @Nullable Boolean allowOnlineEditor, @Nullable Boolean allowOnlineIde,
            @Nullable DiagramType diagramType, @Nullable String filePattern) {
        ExerciseType type = ExerciseType.getExerciseTypeFromClass(exerciseClass);
        this(groupId,
                new ExerciseForExerciseGroupDTO(exerciseId, type, title, maxPoints, bonusPoints, includedInOverallScore,
                        type == ExerciseType.PROGRAMMING ? ProgrammingExercise.assessmentTypeOrDefault(assessmentType) : assessmentType, mode == ExerciseMode.TEAM, shortName,
                        projectKey, allowOfflineIde, allowOnlineEditor, allowOnlineIde, diagramType, filePattern));
    }
}
