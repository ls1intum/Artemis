package de.tum.cit.aet.artemis.exam.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The values of an exercise group without its exercises. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseGroupListRowDTO(long id, @Nullable String title, @Nullable Boolean isMandatory) {
}
