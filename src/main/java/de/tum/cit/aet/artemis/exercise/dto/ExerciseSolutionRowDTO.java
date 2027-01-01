package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The columns of an exercise that students may not see, or only after the example solution is published.
 *
 * @param gradingInstructions        the private grading instructions
 * @param exampleSolution            the example solution of a text or file upload exercise
 * @param exampleSolutionModel       the example solution of a modeling exercise
 * @param exampleSolutionExplanation the explanation of that model
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseSolutionRowDTO(@Nullable String gradingInstructions, @Nullable String exampleSolution, @Nullable String exampleSolutionModel,
        @Nullable String exampleSolutionExplanation) {
}
