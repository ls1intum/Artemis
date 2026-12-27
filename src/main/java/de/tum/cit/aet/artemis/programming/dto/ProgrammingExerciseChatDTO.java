package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.SolutionStudyStatus;

/** Exercise metadata for student chat, including the exam guard, the participation lookup mode and the Iris solution study. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProgrammingExerciseChatDTO(long id, String title, ProgrammingLanguage programmingLanguage, @Nullable String problemStatement, @Nullable ZonedDateTime releaseDate,
        @Nullable ZonedDateTime dueDate, ExerciseMode mode, @Nullable Long exerciseGroupId, @Nullable SolutionStudyStatus solutionStudyStatus) {
}
