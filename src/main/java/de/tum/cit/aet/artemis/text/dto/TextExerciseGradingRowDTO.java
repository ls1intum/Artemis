package de.tum.cit.aet.artemis.text.dto;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradingInstructionDTO;

/** A criterion and one optional instruction in instructor-defined order. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TextExerciseGradingRowDTO(long exerciseId, long criterionId, String title, @Nullable Long instructionId, @Nullable Double credits, String gradingScale,
        String instructionDescription, String feedback, @Nullable Integer usageCount) {

    /**
     * @param rows ordered by exercise, criterion and instruction, resolving sort order ties by ID
     * @return the rubric for each exercise, including criteria without instructions
     */
    public static Map<Long, List<GradingCriterionDTO>> byExercise(List<TextExerciseGradingRowDTO> rows) {
        Map<Long, List<GradingCriterionDTO>> criteria = new HashMap<>();
        for (var row : rows) {
            var rubric = criteria.computeIfAbsent(row.exerciseId(), id -> new ArrayList<>());
            if (rubric.isEmpty() || rubric.getLast().id() != row.criterionId()) {
                rubric.add(new GradingCriterionDTO(row.criterionId(), row.title(), new ArrayList<>()));
            }
            if (row.instructionId() != null) {
                rubric.getLast().structuredGradingInstructions()
                        .add(new GradingInstructionDTO(row.instructionId(), row.credits(), row.gradingScale(), row.instructionDescription(), row.feedback(), row.usageCount()));
            }
        }
        return criteria;
    }
}
