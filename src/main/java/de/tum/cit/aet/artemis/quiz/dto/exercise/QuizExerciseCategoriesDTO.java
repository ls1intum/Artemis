package de.tum.cit.aet.artemis.quiz.dto.exercise;

import java.util.Set;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The categories of a quiz exercise, written on their own once the rest of the quiz can no longer be edited.
 *
 * @param categories the categories, each serialized as a JSON document; an empty or missing set removes all categories. A missing set is
 *                       accepted because {@link JsonInclude.Include#NON_EMPTY} leaves an empty set out of the JSON.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizExerciseCategoriesDTO(@Nullable Set<@NotNull String> categories) {

    public QuizExerciseCategoriesDTO {
        categories = categories == null ? Set.of() : categories;
    }
}
