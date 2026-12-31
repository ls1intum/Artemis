package de.tum.cit.aet.artemis.athena.dto;

import java.util.List;
import java.util.Set;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;

/**
 * A DTO representing a ModelingExercise, for transferring data to Athena
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ModelingExerciseDTO(long id, String title, double maxPoints, double bonusPoints, String gradingInstructions, List<GradingCriterionDTO> gradingCriteria,
        String problemStatement, String exampleSolution) implements ExerciseBaseDTO {

    /**
     * Create a new ModelingExerciseDTO from a modeling exercise and its grading criteria
     *
     * @param exercise        The modeling exercise for which a ModelingExerciseDTO should be constructed
     * @param gradingCriteria The grading criteria of the exercise
     * @return The ModelingExerciseDTO representation of the provided exercise
     */
    public static ModelingExerciseDTO of(@NotNull AthenaExerciseDTO exercise, @Nullable Set<GradingCriterion> gradingCriteria) {
        var content = exercise.modeling();
        return new ModelingExerciseDTO(exercise.id(), exercise.title(), content.maxPoints(), content.bonusPoints(), content.gradingInstructions(),
                gradingCriteria == null ? List.of() : GradingCriterionDTO.ofAll(gradingCriteria), content.problemStatement(), content.exampleSolutionModel());
    }

    /**
     * Retrieve the type of the exercise. This is used by Athena to determine whether the correct exercise type was sent.
     *
     * @return "modeling"
     */
    public String getType() {
        return "modeling";
    }
}
