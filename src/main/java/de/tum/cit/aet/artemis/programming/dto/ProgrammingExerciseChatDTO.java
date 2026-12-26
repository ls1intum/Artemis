package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;

/** Exercise metadata for student chat, including the exam guard and the participation lookup mode. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProgrammingExerciseChatDTO(long id, String title, ProgrammingLanguage programmingLanguage, @Nullable String problemStatement, @Nullable ZonedDateTime releaseDate,
        @Nullable ZonedDateTime dueDate, ExerciseMode mode, @Nullable Long exerciseGroupId) {
}
