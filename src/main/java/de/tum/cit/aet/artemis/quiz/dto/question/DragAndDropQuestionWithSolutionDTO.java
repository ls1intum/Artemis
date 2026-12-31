package de.tum.cit.aet.artemis.quiz.dto.question;

import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import de.tum.cit.aet.artemis.quiz.domain.DragAndDropMapping;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestion;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestionContent;
import de.tum.cit.aet.artemis.quiz.dto.DragAndDropMappingDTO;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public record DragAndDropQuestionWithSolutionDTO(@JsonUnwrapped DragAndDropQuestionWithoutSolutionDTO dragAndDropQuestionWithoutSolutionDTO,
        List<DragAndDropMappingDTO> correctMappings) {

    /**
     * Creates a DragAndDropQuestionWithSolutionDTO from the given question.
     *
     * @param dragAndDropQuestion the drag-and-drop question
     * @return the DTO
     */
    public static DragAndDropQuestionWithSolutionDTO of(DragAndDropQuestion dragAndDropQuestion) {
        return of(dragAndDropQuestion.getId(), DragAndDropQuestionWithoutSolutionDTO.of(dragAndDropQuestion), dragAndDropQuestion.getCorrectMappings());
    }

    static DragAndDropQuestionWithSolutionDTO of(Long questionId, String storedBackgroundFilePath, DragAndDropQuestionContent content) {
        return of(questionId, DragAndDropQuestionWithoutSolutionDTO.of(questionId, storedBackgroundFilePath, content.getDropLocations(), content.getDragItems()),
                content.resolveCorrectMappings());
    }

    private static DragAndDropQuestionWithSolutionDTO of(Long questionId, DragAndDropQuestionWithoutSolutionDTO question, Set<DragAndDropMapping> correctMappings) {
        return new DragAndDropQuestionWithSolutionDTO(question, correctMappings.stream().map(mapping -> DragAndDropMappingDTO.of(questionId, mapping)).toList());
    }

}
